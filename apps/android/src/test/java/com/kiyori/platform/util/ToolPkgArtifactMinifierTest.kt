package com.kiyori.platform.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolPkgArtifactMinifierTest {
    private val metadata = "/* METADATA\n{ name: \"example\" }\n*/"

    @Test
    fun preservesStrictDirectiveWhenSeparatingCompilerEmittedMetadata() {
        val code = "exports.run = () => 42;"
        for (directive in listOf("\"use strict\";", "'use strict';")) {
            val split = requireNotNull(ToolPkgArtifactMinifier.splitLeadingMetadataBlock("$directive\n$metadata\n$code"))
            assertEquals(metadata, split.metadataBlock)
            assertEquals("$directive\n\n$code", split.body)
        }
    }

    @Test
    fun doesNotTreatCommentsAfterExecutableCodeAsMetadata() {
        assertNull(ToolPkgArtifactMinifier.splitLeadingMetadataBlock("run();\n$metadata"))
    }
}
