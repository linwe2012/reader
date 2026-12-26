package com.linleon.reader.model

/** Curated, verified public OPDS catalog that users can browse with one tap. */
data class PublicOpdsCatalog(
    val id: String,
    val name: String,
    val description: String,
    val languageCode: String,
    val url: String,
    val type: SourceType,
    val requiresCleartext: Boolean = false,
) {
    /** Converts this curated catalog entry into a saved [SourceProfile]. */
    fun toSourceProfile(createdAtEpochMs: Long = System.currentTimeMillis()): SourceProfile =
        SourceProfile(
            id = id,
            name = name,
            type = type,
            hostOrUrl = url,
            createdAtEpochMs = createdAtEpochMs,
        )
}

/** Built-in list of verified open-access OPDS 1.2 / 2.0 public book catalogs. */
object PublicOpdsCatalogs {
    val items: List<PublicOpdsCatalog> =
        listOf(
            PublicOpdsCatalog(
                id = "public_opds_gutenberg",
                name = "Project Gutenberg", // i18n-ignore
                description = "70,000+ public domain classics (XML feed sunsets in 2027)", // i18n-ignore
                languageCode = "EN",
                url = "https://www.gutenberg.org/ebooks/search.opds/",
                type = SourceType.OPDS_1_2,
            ),
            PublicOpdsCatalog(
                id = "public_opds_open_library",
                name = "Open Library", // i18n-ignore
                description = "Open-access & borrowable books via Internet Archive", // i18n-ignore
                languageCode = "EN",
                url = "https://openlibrary.org/opds/",
                type = SourceType.OPDS_2_0,
            ),
            PublicOpdsCatalog(
                id = "public_opds_openedition",
                name = "OpenEdition Books", // i18n-ignore
                description = "Open-access academic & humanities books", // i18n-ignore
                languageCode = "FR",
                url = "https://opds.openedition.org/",
                type = SourceType.OPDS_1_2,
            ),
            PublicOpdsCatalog(
                id = "public_opds_cbeta",
                name = "CBETA", // i18n-ignore
                description = "Traditional Chinese Buddhist canon & classical texts", // i18n-ignore
                languageCode = "ZH",
                url = "https://cbeta.org/opds",
                type = SourceType.OPDS_1_2,
            ),
            PublicOpdsCatalog(
                id = "public_opds_aozora",
                name = "Aozora Bunko (Revised)", // i18n-ignore
                description = "Japanese public domain literature (HTTP catalog)", // i18n-ignore
                languageCode = "JA",
                url = "http://aozora.textlive.net/catalog.opds",
                type = SourceType.OPDS_1_2,
                requiresCleartext = true,
            ),
        )

    /** Returns an existing saved [SourceProfile] matching [catalog] by ID or normalized URL. */
    fun findMatchingProfile(
        profiles: List<SourceProfile>,
        catalog: PublicOpdsCatalog,
    ): SourceProfile? {
        val targetUrl = normalizeUrl(catalog.url)
        return profiles.firstOrNull { profile ->
            profile.id == catalog.id || normalizeUrl(profile.hostOrUrl) == targetUrl
        }
    }

    private fun normalizeUrl(raw: String): String =
        raw
            .trim()
            .trimEnd('/')
            .lowercase()
}
