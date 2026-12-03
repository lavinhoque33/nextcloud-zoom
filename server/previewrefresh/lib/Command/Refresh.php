<?php

declare(strict_types=1);

/**
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

namespace OCA\PreviewRefresh\Command;

use OCA\PreviewRefresh\Service\PreviewRefresher;
use Symfony\Component\Console\Command\Command;
use Symfony\Component\Console\Input\InputArgument;
use Symfony\Component\Console\Input\InputInterface;
use Symfony\Component\Console\Input\InputOption;
use Symfony\Component\Console\Output\OutputInterface;

class Refresh extends Command {
	public function __construct(
		private readonly PreviewRefresher $refresher,
	) {
		parent::__construct();
	}

	protected function configure(): void {
		$this->setName('previewrefresh:refresh')
			->setDescription('Rescan files and delete the thumbnails of files changed outside Nextcloud, so they are made again')
			->addArgument('path', InputArgument::OPTIONAL, 'only this folder or file, eg. "alice/files/Photos"; all users\' files if omitted')
			->addOption('force', null, InputOption::VALUE_NONE, 'delete every thumbnail under the path, not only outdated ones')
			->addOption('skip-scan', null, InputOption::VALUE_NONE, 'do not rescan the files first');
	}

	protected function execute(InputInterface $input, OutputInterface $output): int {
		$path = $input->getArgument('path');
		$scan = !$input->getOption('skip-scan');
		$force = (bool)$input->getOption('force');
		if ($path === null && $force) {
			$output->writeln('<error>--force needs a path; occ preview:cleanup deletes every thumbnail</error>');
			return self::INVALID;
		}

		$result = $path === null
			? $this->refresher->refreshAll($scan)
			: $this->refresher->refreshPath($path, $scan, $force);

		if ($scan) {
			$output->writeln("Scanned {$result->scannedFolders} folders and {$result->scannedFiles} files");
		}
		$output->writeln("Deleted {$result->previews} thumbnails of {$result->files} files");
		return self::SUCCESS;
	}
}
