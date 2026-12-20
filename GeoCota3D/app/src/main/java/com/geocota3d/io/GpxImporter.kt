package com.geocota3d.io

import android.util.Xml
import com.geocota3d.data.AltitudeSource
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

object GpxImporter {

    fun read(input: InputStream, fallbackName: String): ImportedTrack {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        val points = ArrayList<RawPoint>()
        var name: String? = null
        var author: String? = null
        var source: AltitudeSource? = null
        var baseHpa: Double? = null
        var current: RawPoint? = null
        val path = ArrayList<String>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = local(parser.name)
                    path.add(tag)
                    if (tag == "trkpt" || tag == "rtept") {
                        val lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                        val lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()
                        current = if (lat != null && lon != null) RawPoint(lat, lon) else null
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty() && path.isNotEmpty()) {
                        val tag = path.last()
                        val p = current
                        if (p != null) {
                            val v = text.toDoubleOrNull()
                            when (tag) {
                                "ele" -> p.ele = v
                                "time" -> p.time = ImportNormalizer.parseTime(text)
                                "rel" -> p.rel = v
                                "relRaw" -> p.relRaw = v
                                "dist" -> p.dist = v
                                "speed" -> p.speed = v
                                "hpa" -> p.hpa = v
                                "gpsAlt" -> p.gpsAlt = v
                                "vacc" -> p.vacc = v
                                "hacc" -> p.hacc = v
                                "dem" -> p.dem = v
                            }
                        } else {
                            when {
                                tag == "name" && path.contains("author") -> author = text
                                tag == "name" && name == null -> name = text
                                tag == "source" -> source = runCatching { AltitudeSource.valueOf(text) }.getOrNull()
                                tag == "baseHpa" -> baseHpa = text.toDoubleOrNull()
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = local(parser.name)
                    if ((tag == "trkpt" || tag == "rtept") && current != null) {
                        points.add(current!!)
                        current = null
                    }
                    if (path.isNotEmpty()) path.removeAt(path.lastIndex)
                }
            }
            event = parser.next()
        }
        val (samples, hasRel) = ImportNormalizer.toSamples(points)
        return ImportedTrack(
            name = name ?: fallbackName,
            startedAt = samples.first().timestamp,
            source = if (hasRel) (source ?: AltitudeSource.IMPORTED) else AltitudeSource.IMPORTED,
            basePressureHpa = baseHpa,
            samples = samples,
            author = author,
        )
    }

    private fun local(name: String) = name.substringAfter(':')
}
