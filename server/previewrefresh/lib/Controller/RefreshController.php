<?php

declare(strict_types=1);

/**
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

namespace OCA\PreviewRefresh\Controller;

use OCA\PreviewRefresh\Service\PreviewRefresher;
use OCP\AppFramework\Http;
use OCP\AppFramework\Http\Attribute\ApiRoute;
use OCP\AppFramework\Http\Attribute\NoAdminRequired;
use OCP\AppFramework\Http\DataResponse;
use OCP\AppFramework\OCSController;
use OCP\Files\IRootFolder;
use OCP\Files\NotFoundException;
use OCP\Files\NotPermittedException;
use OCP\IRequest;
use OCP\IUserSession;
use OCP\Lock\LockedException;

class RefreshController extends OCSController {
	public function __construct(
		string $appName,
		IRequest $request,
		private readonly IUserSession $userSession,
		private readonly IRootFolder $rootFolder,
		private readonly PreviewRefresher $refresher,
	) {
		parent::__construct($appName, $request);
	}

	/**
	 * Rescan a folder or file of the current user and redo its thumbnails
	 *
	 * @param string $path Path in the user's files, eg. "/Photos/2026"
	 * @param bool $force Delete every thumbnail in it, not only those made from an older version of their file
	 * @return DataResponse<Http::STATUS_OK, array{files: int, previews: int}, array{}>|DataResponse<Http::STATUS_BAD_REQUEST|Http::STATUS_NOT_FOUND|Http::STATUS_LOCKED, array{error: string}, array{}>
	 *
	 * 200: Thumbnails deleted; they are made again when next requested
	 * 400: Invalid path
	 * 404: Path not found
	 * 423: Another scan of these files is running
	 */
	#[NoAdminRequired]
	#[ApiRoute(verb: 'POST', url: '/api/v1/refresh')]
	public function refresh(string $path, bool $force = false): DataResponse {
		try {
			$node = $this->rootFolder->getUserFolder($this->userSession->getUser()->getUID())->get($path);
			$result = $this->refresher->refreshPath($node->getPath(), true, $force);
		} catch (NotPermittedException) {
			return new DataResponse(['error' => 'invalid-path'], Http::STATUS_BAD_REQUEST);
		} catch (NotFoundException) {
			return new DataResponse(['error' => 'not-found'], Http::STATUS_NOT_FOUND);
		} catch (LockedException) {
			return new DataResponse(['error' => 'busy'], Http::STATUS_LOCKED);
		}

		return new DataResponse(['files' => $result->files, 'previews' => $result->previews]);
	}
}
