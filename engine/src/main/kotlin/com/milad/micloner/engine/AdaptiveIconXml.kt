package com.milad.micloner.engine

import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ValueType

/** v1.3.1 S9: compiled `<adaptive-icon>` (binary XML) with background / foreground / optional monochrome references. */
object AdaptiveIconXml {
    const val ID_DRAWABLE = 0x01010199

    fun build(background: Int, foreground: Int, monochrome: Int?): ByteArray {
        val doc = ResXmlDocument()
        val root = doc.newElement("adaptive-icon")
        fun layer(tag: String, id: Int) {
            root.newElement(tag).getOrCreateAndroidAttribute("drawable", ID_DRAWABLE).setTypeAndData(ValueType.REFERENCE, id)
        }
        layer("background", background)
        layer("foreground", foreground)
        if (monochrome != null) layer("monochrome", monochrome)
        doc.refreshFull()
        return doc.bytes
    }
}
