package com.milad.micloner.engine

import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.0 #73: the pre-build preview is a read-only dry run that matches the build and warms the analysis cache. */
class V150PreviewTest {
    @Test fun previewMatchesBuildAndWarmsCache() = kotlinx.coroutines.runBlocking {
        val fixture = java.io.File(javaClass.classLoader.getResource("fixture.apk")!!.toURI())
        val before = fixture.lastModified() to fixture.length()
        SourceAnalysis.clear()
        val p = BuildPreview.run(listOf(fixture), "com.example.fixture.clone7", deep = true)
        assertEquals("com.example.fixture", p.oldPackage)
        assertEquals("com.example.fixture.clone7", p.newPackage)
        p.authorities.forEach { (a, b) -> assertTrue("$a → $b", !b.startsWith("com.example.fixture.") || b.startsWith("com.example.fixture.clone7") || a == b) }
        assertEquals(before, fixture.lastModified() to fixture.length())
        val work = java.nio.file.Files.createTempDirectory("prev").toFile()
        val key = SigningKeyStore(java.io.File(work, "key.p12"), "pw".toCharArray()).loadOrCreate()
        val ev = CloneEngine(key).clone(CloneRequest(listOf(fixture), "com.example.fixture.clone7", deepRewrite = true), work).toList()
        ev.filterIsInstance<CloneEvent.Failed>().firstOrNull()?.let { throw it.error }
        val r = ev.filterIsInstance<CloneEvent.Finished>().single().result
        assertTrue(r.report.analysisCached)
        if (!p.deep) assertTrue(p.renamed.isEmpty()) else assertEquals(p.deep, !r.report.deepRewrite.startsWith("skipped"))
        SourceAnalysis.clear()
    }
}
