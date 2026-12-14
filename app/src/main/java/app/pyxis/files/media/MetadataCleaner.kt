package app.pyxis.files.media

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.RandomAccessFile

/** Kinds of hidden data in photos and videos that can identify a person or place. */
enum class MetaGroup {
    /** GPS position, altitude, direction. */
    LOCATION,

    /** Camera make/model, lens, software, maker notes. */
    DEVICE,

    /** Owner, author, serial numbers, comments and descriptions. */
    PERSONAL,

    /** When the photo or video was taken. */
    DATE;

    /**
     * Worth a warning before sharing. Nearly every phone photo names its camera model and date,
     * so warning about those would fire on every share; location and personal data are the risk.
     */
    val critical: Boolean get() = this == LOCATION || this == PERSONAL
}

/**
 * Finds and removes hidden data from photos (JPEG, PNG, WebP: EXIF and XMP location) and
 * videos (MP4, MOV, 3GP: QuickTime/MP4 location, device and date tags).
 *
 * Videos are cleaned in place without rewriting the file: the tag boxes are renamed to
 * "free", which every player skips. The file size and the video data stay untouched.
 */
object MetadataCleaner {
    private val imageExt = setOf("jpg", "jpeg", "png", "webp")
    private val videoExt = setOf("mp4", "m4v", "mov", "3gp", "3g2")

    fun supports(name: String): Boolean = name.substringAfterLast('.', "").lowercase().let { it in imageExt || it in videoExt }

    /** Which kinds of hidden data the file contains (empty if none or unsupported). */
    fun scan(file: File): Set<MetaGroup> = runCatching {
        when (file.extension.lowercase()) {
            in imageExt -> image(file, null)
            in videoExt -> mp4(file, null)
            else -> emptySet()
        }
    }.getOrDefault(emptySet())

    /**
     * Removes the given kinds of data from [file] in place and keeps its modification time.
     * Returns what was removed. Throws if the file can't be written.
     */
    fun clean(file: File, groups: Set<MetaGroup>): Set<MetaGroup> {
        if (groups.isEmpty()) return emptySet()
        val modified = file.lastModified()
        val removed = when (file.extension.lowercase()) {
            in imageExt -> image(file, groups)
            in videoExt -> mp4(file, groups)
            else -> emptySet()
        }
        if (removed.isNotEmpty() && modified > 0) file.setLastModified(modified)
        return removed
    }

    // ------------------------------------------------------------------ photos

    private val TAGS: Map<MetaGroup, List<String>> = mapOf(
        MetaGroup.LOCATION to listOf(
            "GPSVersionID", "GPSLatitudeRef", "GPSLatitude", "GPSLongitudeRef", "GPSLongitude", "GPSAltitudeRef", "GPSAltitude",
            "GPSTimeStamp", "GPSSatellites", "GPSStatus", "GPSMeasureMode", "GPSDOP", "GPSSpeedRef", "GPSSpeed", "GPSTrackRef",
            "GPSTrack", "GPSImgDirectionRef", "GPSImgDirection", "GPSMapDatum", "GPSDestLatitudeRef", "GPSDestLatitude",
            "GPSDestLongitudeRef", "GPSDestLongitude", "GPSDestBearingRef", "GPSDestBearing", "GPSDestDistanceRef",
            "GPSDestDistance", "GPSProcessingMethod", "GPSAreaInformation", "GPSDateStamp", "GPSDifferential",
            "GPSHPositioningError",
        ),
        MetaGroup.DEVICE to listOf(
            "Make", "Model", "Software", "LensMake", "LensModel", "LensSpecification", "ImageUniqueID", "MakerNote",
        ),
        MetaGroup.PERSONAL to listOf(
            "Artist", "CameraOwnerName", "BodySerialNumber", "LensSerialNumber", "UserComment", "ImageDescription", "Copyright",
        ),
        MetaGroup.DATE to listOf(
            "DateTime", "DateTimeOriginal", "DateTimeDigitized", "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized",
            "SubSecTime", "SubSecTimeOriginal", "SubSecTimeDigitized",
        ),
    )

    /** XMP fields that carry the same kind of data (e.g. written by photo editors). */
    private val XMP_HINTS: Map<MetaGroup, List<String>> = mapOf(
        MetaGroup.LOCATION to listOf("exif:GPS", "photoshop:City", "Iptc4xmpCore:Location", "photoshop:Country"),
        MetaGroup.PERSONAL to listOf("dc:creator", "photoshop:AuthorsPosition"),
    )

    private fun image(file: File, remove: Set<MetaGroup>?): Set<MetaGroup> {
        val exif = ExifInterface(file.path)
        val found = mutableSetOf<MetaGroup>()
        for ((group, tags) in TAGS) {
            if (tags.any { !exif.getAttribute(it).isNullOrBlank() }) found += group
        }
        val xmp = exif.getAttribute(ExifInterface.TAG_XMP).orEmpty()
        val xmpGroups = XMP_HINTS.filterValues { hints -> hints.any { xmp.contains(it) } }.keys
        found += xmpGroups
        if (remove == null) return found

        val removed = found intersect remove
        if (removed.isEmpty()) return emptySet()
        for (group in removed) TAGS[group]?.forEach { exif.setAttribute(it, null) }
        // XMP is kept (motion photos and edits rely on it) unless it carries data the user removes.
        if (xmpGroups.any { it in remove }) exif.setAttribute(ExifInterface.TAG_XMP, null)
        exif.saveAttributes()
        return removed
    }

    // ------------------------------------------------------------------ videos (ISO BMFF / QuickTime)

    private fun udtaGroup(type: String): MetaGroup? = when (type) {
        "©xyz", "loci" -> MetaGroup.LOCATION
        "©mak", "©mod", "©swr", "©too" -> MetaGroup.DEVICE
        "©aut", "©ART", "©cmt", "©des", "auth", "©inf" -> MetaGroup.PERSONAL
        "©day" -> MetaGroup.DATE
        else -> null
    }

    /** Apple "mdta" keys, e.g. com.apple.quicktime.location.ISO6709. */
    private fun keyGroup(key: String): MetaGroup? {
        val k = key.lowercase()
        return when {
            "location" in k -> MetaGroup.LOCATION
            k.endsWith(".make") || k.endsWith(".model") || k.endsWith(".software") || ".camera." in k -> MetaGroup.DEVICE
            k.endsWith(".author") || k.endsWith(".artist") || k.endsWith(".comment") || k.endsWith(".description") ||
                k.endsWith(".displayname") -> MetaGroup.PERSONAL
            k.endsWith(".creationdate") -> MetaGroup.DATE
            else -> null
        }
    }

    private fun mp4(file: File, remove: Set<MetaGroup>?): Set<MetaGroup> {
        val found = mutableSetOf<MetaGroup>()
        val removed = mutableSetOf<MetaGroup>()
        RandomAccessFile(file, if (remove == null) "r" else "rw").use { raf ->
            val type4 = ByteArray(4)

            /** Calls [visit] for every box between [start] and [end]: type, position, header size, total size. */
            fun boxes(start: Long, end: Long, visit: (String, Long, Int, Long) -> Unit) {
                var pos = start
                while (pos + 8 <= end) {
                    raf.seek(pos)
                    var size = raf.readInt().toLong() and 0xFFFFFFFFL
                    raf.readFully(type4)
                    val type = String(type4, Charsets.ISO_8859_1)
                    var header = 8
                    when (size) {
                        1L -> { size = raf.readLong(); header = 16 }
                        0L -> size = end - pos
                    }
                    if (size < header || pos + size > end) return
                    visit(type, pos, header, size)
                    pos += size
                }
            }

            fun hit(group: MetaGroup, boxPos: Long) {
                found += group
                if (remove != null && group in remove) {
                    raf.seek(boxPos + 4)
                    raf.write("free".toByteArray(Charsets.ISO_8859_1))
                    removed += group
                }
            }

            fun udta(start: Long, end: Long) = boxes(start, end) { type, pos, _, _ -> udtaGroup(type)?.let { hit(it, pos) } }

            fun meta(start: Long, end: Long) {
                // QuickTime "meta" starts with its children; the ISO variant has 4 bytes version/flags first.
                raf.seek(start + 4)
                raf.readFully(type4)
                val first = if (String(type4, Charsets.ISO_8859_1) == "hdlr") start else start + 4
                val keys = mutableMapOf<Int, MetaGroup>()
                boxes(first, end) { type, pos, header, size ->
                    if (type != "keys") return@boxes
                    raf.seek(pos + header + 4)
                    val count = raf.readInt()
                    var q = pos + header + 8
                    for (i in 1..count) {
                        if (q + 8 > pos + size) break
                        raf.seek(q)
                        val keySize = raf.readInt()
                        if (keySize < 8 || keySize > 4096 || q + keySize > pos + size) break
                        raf.skipBytes(4) // namespace, usually "mdta"
                        val name = ByteArray(keySize - 8).also { raf.readFully(it) }
                        keyGroup(String(name, Charsets.UTF_8))?.let { keys[i] = it }
                        q += keySize
                    }
                }
                boxes(first, end) { type, pos, header, size ->
                    when (type) {
                        "ilst" -> boxes(pos + header, pos + size) { item, itemPos, _, _ ->
                            // With a "keys" table the item type is the 1-based key index.
                            raf.seek(itemPos + 4)
                            val index = raf.readInt()
                            (keys[index] ?: udtaGroup(item))?.let { hit(it, itemPos) }
                        }
                    }
                }
            }

            fun container(start: Long, end: Long) {
                boxes(start, end) { type, pos, header, size ->
                    when (type) {
                        "udta" -> {
                            udta(pos + header, pos + size)
                            boxes(pos + header, pos + size) { t, p, h, s -> if (t == "meta") meta(p + h, p + s) }
                        }
                        "meta" -> meta(pos + header, pos + size)
                        "trak" -> container(pos + header, pos + size)
                    }
                }
            }

            boxes(0, raf.length()) { type, pos, header, size ->
                when (type) {
                    "moov" -> container(pos + header, pos + size)
                    "meta" -> meta(pos + header, pos + size)
                }
            }
        }
        return if (remove == null) found else removed
    }
}
