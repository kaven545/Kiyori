package io.legado.app.exception

import io.legado.app.R
import io.legado.app.embedded.appCtx

class NoBooksDirException: NoStackTraceException(appCtx.getString(R.string.no_books_dir))