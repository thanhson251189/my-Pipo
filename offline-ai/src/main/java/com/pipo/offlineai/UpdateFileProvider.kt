package com.pipo.offlineai

import androidx.core.content.FileProvider

/** Dedicated FileProvider subclass so manifest merger does not clash with upstream's provider. */
class UpdateFileProvider : FileProvider()
