package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ValueType

/**
 * v2.8.0 #21: compiled `<network-security-config>` binary XML trusting system + user CA certificates
 * (for HTTP Toolkit / Charles / mitmproxy inspection). Respects [cleartextPermitted].
 */
object NetworkSecurityConfigXml {
    const val ENTRY_NAME = "mc_network_security_config"
    const val FILE_PATH = "res/xml/mc_network_security_config.xml"

    fun build(cleartextPermitted: Boolean): ByteArray {
        val doc = ResXmlDocument()
        val root = doc.newElement("network-security-config")
        val base = root.newElement("base-config")
        base.getOrCreateAttribute("cleartextTrafficPermitted", 0)
            .setTypeAndData(ValueType.BOOLEAN, if (cleartextPermitted) -1 else 0)
        val anchors = base.newElement("trust-anchors")
        anchors.newElement("certificates").getOrCreateAttribute("src", 0).setValueAsString("system")
        anchors.newElement("certificates").getOrCreateAttribute("src", 0).setValueAsString("user")
        doc.refreshFull()
        return doc.bytes
    }
}
