<?php

declare(strict_types=1);

/**
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

namespace OCA\PreviewRefresh\Service;

use OC\Files\SetupManager;
use OC\Files\Utils\Scanner;
use OC\Preview\PreviewService;
use OCP\EventDispatcher\IEventDispatcher;
use OCP\Files\Folder;
use OCP\Files\IRootFolder;
use OCP\Files\Node;
use OCP\Files\NotFoundException;
use OCP\IDBConnection;
use OCP\IUser;
use OCP\IUserManager;
use Psr\Log\LoggerInterface;

/**
 * Nextcloud deletes a file's thumbnails only when the file is written through Nextcloud. A rescan notices files
 * changed on disk, but their old thumbnails keep being served: a thumbnail is looked up by file id, and the ETag
 * of the file version it was made from is stored but never compared. Deleted thumbnails are made again on the
 * next request.
 */
class PreviewRefresher {
	private const CHUNK_SIZE = 1000;

	public function __construct(
		private readonly IRootFolder $rootFolder,
		private readonly IUserManager $userManager,
		private readonly IDBConnection $db,
		private readonly IEventDispatcher $eventDispatcher,
		private readonly LoggerInterface $logger,
		private readonly SetupManager $setupManager,
		private readonly PreviewService $previewService,
	) {
	}

	/**
	 * Rescans every user's files and deletes all thumbnails made from an older version of their file.
	 */
	public function refreshAll(bool $scan): RefreshResult {
		$result = new RefreshResult();
		if ($scan) {
			$this->userManager->callForSeenUsers(function (IUser $user) use ($result): void {
				$this->scan($user, '/' . $user->getUID() . '/files', $result);
			});
		}

		$qb = $this->db->getQueryBuilder();
		$qb->selectDistinct(['p.file_id', 'f.etag'])
			->from('previews', 'p')
			->innerJoin('p', 'filecache', 'f', $qb->expr()->eq('f.fileid', 'p.file_id'))
			->where($qb->expr()->neq('p.etag', 'f.etag'));
		$etags = [];
		foreach ($qb->executeQuery()->iterateAssociative() as $row) {
			$etags[(int)$row['file_id']] = (string)$row['etag'];
		}

		$this->deletePreviews($etags, false, $result);
		return $result;
	}

	/**
	 * Rescans a folder or file, eg. "/alice/files/Photos", and deletes the outdated thumbnails in it; with $force
	 * all of them.
	 *
	 * @throws NotFoundException
	 */
	public function refreshPath(string $path, bool $scan, bool $force): RefreshResult {
		$path = '/' . trim($path, '/');
		$uid = explode('/', $path)[1];
		$user = $this->userManager->get($uid) ?? throw new NotFoundException("Unknown user $uid");

		$result = new RefreshResult();
		if ($scan) {
			$this->scan($user, $path, $result);
		}

		$etags = [];
		$this->collectEtags($this->rootFolder->get($path), $etags);
		$this->deletePreviews($etags, $force, $result);
		return $result;
	}

	/**
	 * The same scan as `occ files:scan --path`; it also updates the folders' ETags so clients see the changes.
	 */
	private function scan(IUser $user, string $path, RefreshResult $result): void {
		$scanner = new Scanner($user, $this->db, $this->eventDispatcher, $this->logger, $this->setupManager);
		$scanner->listen('\OC\Files\Utils\Scanner', 'scanFile', function () use ($result): void {
			$result->scannedFiles++;
		});
		$scanner->listen('\OC\Files\Utils\Scanner', 'scanFolder', function () use ($result): void {
			$result->scannedFolders++;
		});
		$scanner->scan($path, true);
	}

	/**
	 * @param array<int, string> $etags current ETag by file id
	 */
	private function collectEtags(Node $node, array &$etags): void {
		if ($node instanceof Folder) {
			foreach ($node->getDirectoryListing() as $child) {
				$this->collectEtags($child, $etags);
			}
		} else {
			$etags[$node->getId()] = $node->getEtag();
		}
	}

	/**
	 * @param array<int, string> $etags current ETag by file id
	 */
	private function deletePreviews(array $etags, bool $force, RefreshResult $result): void {
		foreach (array_chunk(array_keys($etags), self::CHUNK_SIZE) as $fileIds) {
			foreach ($this->previewService->getAvailablePreviews($fileIds) as $fileId => $previews) {
				$deleted = 0;
				foreach ($previews as $preview) {
					if ($force || $preview->getEtag() !== $etags[$fileId]) {
						$this->previewService->deletePreview($preview);
						$deleted++;
					}
				}
				if ($deleted > 0) {
					$result->files++;
					$result->previews += $deleted;
				}
			}
		}
	}
}
