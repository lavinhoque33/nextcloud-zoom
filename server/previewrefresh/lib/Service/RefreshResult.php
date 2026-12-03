<?php

declare(strict_types=1);

/**
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

namespace OCA\PreviewRefresh\Service;

final class RefreshResult {
	public int $scannedFolders = 0;
	public int $scannedFiles = 0;
	/** Files whose thumbnails were deleted. */
	public int $files = 0;
	/** Deleted thumbnails; a file has one per size. */
	public int $previews = 0;
}
