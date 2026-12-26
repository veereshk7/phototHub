package com.photohub.core.deletion

import android.net.Uri

data class VerifiedTransferItem(
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String
)

data class VerifiedBatchSummary(
    val items: List<VerifiedTransferItem>
) {
    val totalCount: Int get() = items.size
    val totalBytes: Long get() = items.sumOf { it.sizeBytes }
    val uris: List<Uri> get() = items.map { it.uri }
}
