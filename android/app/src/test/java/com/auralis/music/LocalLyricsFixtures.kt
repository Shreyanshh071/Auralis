package com.auralis.music

import java.io.File

/**
 * Resolves optional local lyrics fixtures (ignored by git) relative to the working directory or
 * ancestor repository root so unit tests stay portable across machines and skip cleanly when absent.
 */
internal fun findLocalLyricsFixture(relativePath: String): File =
    sequenceOf(File("."), File(".."), File("../.."))
        .map { File(it, relativePath) }
        .firstOrNull { it.isFile }
        ?: File(relativePath)
