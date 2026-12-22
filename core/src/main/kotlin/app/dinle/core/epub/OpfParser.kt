package app.dinle.core.epub

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.TextCleaner

data class ManifestItem(val id: String, val href: String, val mediaType: String, val properties: Set<String>)

data class OpfPackage(
    val opfPath: String,
    val title: String?,
    val author: String?,
    val languageTag: String?,
    val manifest: Map<String, ManifestItem>,
    val linearSpine: List<ManifestItem>,
    val coverHref: String?,
    val navHref: String?,
    val ncxHref: String?,
) {
    /** The declared language, when it is one the app reads. */
    val language: BookLanguage? get() = BookLanguage.fromTag(languageTag)
}

/** META-INF/container.xml → OPF → metadata, manifest (hrefs resolved to zip paths), linear spine, cover. */
object OpfParser {
    private const val NCX_TYPE = "application/x-dtbncx+xml"

    fun parse(archive: EpubArchive): OpfPackage {
        val container = archive.readText("META-INF/container.xml") ?: throw EpubException("missing container.xml")
        val opfPath = parseXml(container).descendantsNamed("rootfile")
            .map { it.attr("full-path") }.firstOrNull { it.isNotBlank() }
            ?: throw EpubException("container.xml has no rootfile")
        val opf = parseXml(archive.readText(opfPath) ?: throw EpubException("missing OPF $opfPath"))

        fun meta(name: String, language: BookLanguage?): String? =
            opf.descendantsNamed(name).map { TextCleaner.clean(it.text(), language) }.firstOrNull { it.isNotEmpty() }

        val languageTag = meta("language", null)
        val language = BookLanguage.fromTag(languageTag)

        val manifest = opf.descendantsNamed("item").mapNotNull { item ->
            val id = item.attr("id")
            val href = item.attr("href")
            if (id.isEmpty() || href.isEmpty()) null
            else ManifestItem(
                id = id,
                href = EpubArchive.resolve(opfPath, href),
                mediaType = item.attr("media-type").trim(),
                // v1.6.2: any whitespace run separates properties ("nav\tscripted", a wrapped attribute).
                properties = tokens(item.attr("properties")),
            )
        }.associateBy { it.id }

        val spineEl = opf.descendantsNamed("spine").firstOrNull()
        val linearSpine = spineEl?.descendantsNamed("itemref").orEmpty()
            .filterNot { it.attr("linear").trim().equals("no", ignoreCase = true) }
            .mapNotNull { manifest[it.attr("idref")] }

        // EPUB3 `properties="cover-image"`, else EPUB2 `<meta name="cover" content="<item id>">`. v1.6.2: only when
        // neither names a manifest item, an image item whose id is "cover-image" (a tool convention without the property).
        val declaredCover = manifest.values.firstOrNull { "cover-image" in it.properties }?.href
            ?: opf.descendantsNamed("meta").firstOrNull { it.attr("name").equals("cover", ignoreCase = true) }
                ?.let { manifest[it.attr("content")]?.href }
        val coverHref = declaredCover
            ?: manifest.values.firstOrNull { it.id.equals("cover-image", ignoreCase = true) && it.mediaType.startsWith("image/") }?.href

        return OpfPackage(
            opfPath = opfPath,
            title = meta("title", language),
            author = meta("creator", language),
            languageTag = languageTag,
            manifest = manifest,
            linearSpine = linearSpine,
            coverHref = coverHref,
            navHref = manifest.values.firstOrNull { "nav" in it.properties }?.href,
            ncxHref = spineEl?.attr("toc")?.let { manifest[it]?.href }
                ?: manifest.values.firstOrNull { it.mediaType == NCX_TYPE }?.href,
        )
    }
}

class EpubException(message: String) : Exception(message)
