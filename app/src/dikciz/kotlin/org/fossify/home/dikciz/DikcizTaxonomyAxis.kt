package org.fossify.home.dikciz

/**
 * Single-axis category taxonomies (DW-5, plan section 4.2).
 *
 * The classifier's fine-grained answer is one of 40 leaf
 * domains ([DikcizAppDomain]); what the owner sees is a
 * projection of that domain onto one chosen axis. Every
 * axis answers exactly one partition question, so a bucket
 * never mixes purpose with audience (`Kids`), persona
 * (`Developer`), technology (`AI`) or OS provenance
 * (`System`) the way the 0.116.0 canonical list did. The
 * projection table below is total and single-valued per
 * axis: every domain lands in exactly one bucket on every
 * axis except [DikcizTaxonomyAxis.None], which projects to
 * no category at all (flat list).
 *
 * This file is pure model: nothing here writes config,
 * materialises categories or classifies an app. The
 * on-device classifier (DW-7) produces domains; the
 * organizer projects them through [project].
 */
internal enum class DikcizTaxonomyAxis(val persistedValue: String) {
    /** "What primary job do I open this app to do?" (default) */
    Purpose("purpose"),

    /** "In which area of my day do I reach for this app?" */
    LifeContext("life_context"),

    /** "What action verb am I performing?" */
    ActivityMode("activity_mode"),

    /** No categories: flat A-Z list. */
    None("none"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizTaxonomyAxis? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * The 40 leaf domains. [persistedValue] is the stable id
 * used in bundled classifier assets and eval fixtures; it
 * never changes once shipped, even if a bucket title does.
 */
internal enum class DikcizAppDomain(val persistedValue: String) {
    Messaging("messaging"),
    Email("email"),
    DialerContacts("dialer_contacts"),
    VideoMeetings("video_meetings"),
    SocialFeeds("social_feeds"),
    Dating("dating"),
    NotesTasks("notes_tasks"),
    Calendar("calendar"),
    OfficeDocsPdf("office_docs_pdf"),
    CloudStorage("cloud_storage"),
    Browser("browser"),
    GeneralAssistant("general_assistant"),
    News("news"),
    BooksComics("books_comics"),
    Podcasts("podcasts"),
    LearningEducation("learning_education"),
    TranslationReference("translation_reference"),
    MusicStreaming("music_streaming"),
    VideoStreaming("video_streaming"),
    RadioAudioRec("radio_audio_rec"),
    Camera("camera"),
    PhotoGalleryEdit("photo_gallery_edit"),
    GamesActionRpg("games_action_rpg"),
    GamesCasualPuzzle("games_casual_puzzle"),
    Banking("banking"),
    PaymentsWallet("payments_wallet"),
    InvestingCrypto("investing_crypto"),
    RetailMarketplace("retail_marketplace"),
    GroceriesDeals("groceries_deals"),
    FoodDeliveryDining("food_delivery_dining"),
    MapsNavigation("maps_navigation"),
    TransitRideshare("transit_rideshare"),
    FlightsHotelsAuto("flights_hotels_auto"),
    FitnessSports("fitness_sports"),
    MedicalWellness("medical_wellness"),
    PasswordAuth("password_auth"),
    VpnAdblock("vpn_adblock"),
    SmartHomeHardware("smart_home_hardware"),
    FilesDevAdmin("files_dev_admin"),
    DeviceTools("device_tools"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAppDomain? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal object DikcizTaxonomy {
    /** Purpose buckets, in display order (14). */
    val PURPOSE_BUCKETS: List<String> = listOf(
        "Communication", "Social", "Productivity",
        "Reading & Learning", "Media", "Photos & Camera",
        "Games", "Finance", "Shopping", "Food & Dining",
        "Travel & Transit", "Health & Fitness",
        "Security & Privacy", "Utilities & Control",
    )

    /** Life-context buckets, in display order (6). */
    val LIFE_CONTEXT_BUCKETS: List<String> = listOf(
        "People", "Work & Focus", "Play & Media",
        "Money & Errands", "Out & About", "Home & Device",
    )

    /** Activity-mode buckets, in display order (6). */
    val ACTIVITY_MODE_BUCKETS: List<String> = listOf(
        "Connect", "Create & Work", "Watch, Listen & Read",
        "Spend & Eat", "Move & Care", "Control & Protect",
    )

    fun buckets(axis: DikcizTaxonomyAxis): List<String> =
        when (axis) {
            DikcizTaxonomyAxis.Purpose -> PURPOSE_BUCKETS
            DikcizTaxonomyAxis.LifeContext -> LIFE_CONTEXT_BUCKETS
            DikcizTaxonomyAxis.ActivityMode -> ACTIVITY_MODE_BUCKETS
            DikcizTaxonomyAxis.None -> emptyList()
        }

    /**
     * The bucket [domain] lands in on [axis], or null for
     * [DikcizTaxonomyAxis.None]. Verbatim plan section 4.2
     * projection table; `DikcizTaxonomyAxisTest` pins every
     * cell.
     */
    fun project(
        domain: DikcizAppDomain,
        axis: DikcizTaxonomyAxis,
    ): String? = when (axis) {
        DikcizTaxonomyAxis.None -> null
        DikcizTaxonomyAxis.Purpose -> purposeOf(domain)
        DikcizTaxonomyAxis.LifeContext -> lifeContextOf(domain)
        DikcizTaxonomyAxis.ActivityMode -> activityModeOf(domain)
    }

    private fun purposeOf(domain: DikcizAppDomain): String =
        when (domain) {
            DikcizAppDomain.Messaging,
            DikcizAppDomain.Email,
            DikcizAppDomain.DialerContacts,
            DikcizAppDomain.VideoMeetings,
            -> "Communication"
            DikcizAppDomain.SocialFeeds,
            DikcizAppDomain.Dating,
            -> "Social"
            DikcizAppDomain.NotesTasks,
            DikcizAppDomain.Calendar,
            DikcizAppDomain.OfficeDocsPdf,
            DikcizAppDomain.CloudStorage,
            DikcizAppDomain.Browser,
            DikcizAppDomain.GeneralAssistant,
            -> "Productivity"
            DikcizAppDomain.News,
            DikcizAppDomain.BooksComics,
            DikcizAppDomain.Podcasts,
            DikcizAppDomain.LearningEducation,
            DikcizAppDomain.TranslationReference,
            -> "Reading & Learning"
            DikcizAppDomain.MusicStreaming,
            DikcizAppDomain.VideoStreaming,
            DikcizAppDomain.RadioAudioRec,
            -> "Media"
            DikcizAppDomain.Camera,
            DikcizAppDomain.PhotoGalleryEdit,
            -> "Photos & Camera"
            DikcizAppDomain.GamesActionRpg,
            DikcizAppDomain.GamesCasualPuzzle,
            -> "Games"
            DikcizAppDomain.Banking,
            DikcizAppDomain.PaymentsWallet,
            DikcizAppDomain.InvestingCrypto,
            -> "Finance"
            DikcizAppDomain.RetailMarketplace,
            DikcizAppDomain.GroceriesDeals,
            -> "Shopping"
            DikcizAppDomain.FoodDeliveryDining -> "Food & Dining"
            DikcizAppDomain.MapsNavigation,
            DikcizAppDomain.TransitRideshare,
            DikcizAppDomain.FlightsHotelsAuto,
            -> "Travel & Transit"
            DikcizAppDomain.FitnessSports,
            DikcizAppDomain.MedicalWellness,
            -> "Health & Fitness"
            DikcizAppDomain.PasswordAuth,
            DikcizAppDomain.VpnAdblock,
            -> "Security & Privacy"
            DikcizAppDomain.SmartHomeHardware,
            DikcizAppDomain.FilesDevAdmin,
            DikcizAppDomain.DeviceTools,
            -> "Utilities & Control"
        }

    private fun lifeContextOf(domain: DikcizAppDomain): String =
        when (domain) {
            DikcizAppDomain.Messaging,
            DikcizAppDomain.Email,
            DikcizAppDomain.DialerContacts,
            DikcizAppDomain.VideoMeetings,
            DikcizAppDomain.SocialFeeds,
            DikcizAppDomain.Dating,
            -> "People"
            DikcizAppDomain.NotesTasks,
            DikcizAppDomain.Calendar,
            DikcizAppDomain.OfficeDocsPdf,
            DikcizAppDomain.CloudStorage,
            DikcizAppDomain.Browser,
            DikcizAppDomain.GeneralAssistant,
            DikcizAppDomain.TranslationReference,
            DikcizAppDomain.PasswordAuth,
            DikcizAppDomain.VpnAdblock,
            -> "Work & Focus"
            DikcizAppDomain.News,
            DikcizAppDomain.BooksComics,
            DikcizAppDomain.Podcasts,
            DikcizAppDomain.LearningEducation,
            DikcizAppDomain.MusicStreaming,
            DikcizAppDomain.VideoStreaming,
            DikcizAppDomain.RadioAudioRec,
            DikcizAppDomain.Camera,
            DikcizAppDomain.PhotoGalleryEdit,
            DikcizAppDomain.GamesActionRpg,
            DikcizAppDomain.GamesCasualPuzzle,
            -> "Play & Media"
            DikcizAppDomain.Banking,
            DikcizAppDomain.PaymentsWallet,
            DikcizAppDomain.InvestingCrypto,
            DikcizAppDomain.RetailMarketplace,
            DikcizAppDomain.GroceriesDeals,
            DikcizAppDomain.FoodDeliveryDining,
            -> "Money & Errands"
            DikcizAppDomain.MapsNavigation,
            DikcizAppDomain.TransitRideshare,
            DikcizAppDomain.FlightsHotelsAuto,
            DikcizAppDomain.FitnessSports,
            DikcizAppDomain.MedicalWellness,
            -> "Out & About"
            DikcizAppDomain.SmartHomeHardware,
            DikcizAppDomain.FilesDevAdmin,
            DikcizAppDomain.DeviceTools,
            -> "Home & Device"
        }

    private fun activityModeOf(domain: DikcizAppDomain): String =
        when (domain) {
            DikcizAppDomain.Messaging,
            DikcizAppDomain.Email,
            DikcizAppDomain.DialerContacts,
            DikcizAppDomain.VideoMeetings,
            DikcizAppDomain.SocialFeeds,
            DikcizAppDomain.Dating,
            -> "Connect"
            DikcizAppDomain.NotesTasks,
            DikcizAppDomain.Calendar,
            DikcizAppDomain.OfficeDocsPdf,
            DikcizAppDomain.CloudStorage,
            DikcizAppDomain.Browser,
            DikcizAppDomain.GeneralAssistant,
            DikcizAppDomain.Camera,
            DikcizAppDomain.PhotoGalleryEdit,
            -> "Create & Work"
            DikcizAppDomain.News,
            DikcizAppDomain.BooksComics,
            DikcizAppDomain.Podcasts,
            DikcizAppDomain.LearningEducation,
            DikcizAppDomain.TranslationReference,
            DikcizAppDomain.MusicStreaming,
            DikcizAppDomain.VideoStreaming,
            DikcizAppDomain.RadioAudioRec,
            DikcizAppDomain.GamesActionRpg,
            DikcizAppDomain.GamesCasualPuzzle,
            -> "Watch, Listen & Read"
            DikcizAppDomain.Banking,
            DikcizAppDomain.PaymentsWallet,
            DikcizAppDomain.InvestingCrypto,
            DikcizAppDomain.RetailMarketplace,
            DikcizAppDomain.GroceriesDeals,
            DikcizAppDomain.FoodDeliveryDining,
            -> "Spend & Eat"
            DikcizAppDomain.MapsNavigation,
            DikcizAppDomain.TransitRideshare,
            DikcizAppDomain.FlightsHotelsAuto,
            DikcizAppDomain.FitnessSports,
            DikcizAppDomain.MedicalWellness,
            -> "Move & Care"
            DikcizAppDomain.PasswordAuth,
            DikcizAppDomain.VpnAdblock,
            DikcizAppDomain.SmartHomeHardware,
            DikcizAppDomain.FilesDevAdmin,
            DikcizAppDomain.DeviceTools,
            -> "Control & Protect"
        }

    /**
     * Every `categoryHint` in `assets/search/app-aliases.json`
     * mapped to a leaf domain, except `kids`: that hint is an
     * audience, not a purpose, so its apps are labelled per
     * app by what they do (learning, casual game, video) in
     * the popular-apps table instead of inheriting a
     * demographic bucket. `games` is likewise coarse at hint
     * level (it cannot split action/RPG from casual/puzzle);
     * per-app labels override it. A hint absent from this
     * map is unmapped, never guessed.
     */
    val LEGACY_HINT_TO_DOMAIN: Map<String, DikcizAppDomain> = mapOf(
        "adblock" to DikcizAppDomain.VpnAdblock,
        "ai_assistant" to DikcizAppDomain.GeneralAssistant,
        "authenticator" to DikcizAppDomain.PasswordAuth,
        "banking" to DikcizAppDomain.Banking,
        "books" to DikcizAppDomain.BooksComics,
        "browser" to DikcizAppDomain.Browser,
        "calculator" to DikcizAppDomain.DeviceTools,
        "calendar" to DikcizAppDomain.Calendar,
        "calls" to DikcizAppDomain.DialerContacts,
        "camera" to DikcizAppDomain.Camera,
        "clock" to DikcizAppDomain.DeviceTools,
        "cloud" to DikcizAppDomain.CloudStorage,
        "contacts" to DikcizAppDomain.DialerContacts,
        "crypto" to DikcizAppDomain.InvestingCrypto,
        "dating" to DikcizAppDomain.Dating,
        "dev" to DikcizAppDomain.FilesDevAdmin,
        "files" to DikcizAppDomain.FilesDevAdmin,
        "finance" to DikcizAppDomain.Banking,
        "fitness" to DikcizAppDomain.FitnessSports,
        "food" to DikcizAppDomain.FoodDeliveryDining,
        "games" to DikcizAppDomain.GamesActionRpg,
        "health" to DikcizAppDomain.MedicalWellness,
        "investing" to DikcizAppDomain.InvestingCrypto,
        "keyboard" to DikcizAppDomain.DeviceTools,
        "launcher" to DikcizAppDomain.DeviceTools,
        "learning" to DikcizAppDomain.LearningEducation,
        "mail" to DikcizAppDomain.Email,
        "maps" to DikcizAppDomain.MapsNavigation,
        "messaging" to DikcizAppDomain.Messaging,
        "music" to DikcizAppDomain.MusicStreaming,
        "news" to DikcizAppDomain.News,
        "notes" to DikcizAppDomain.NotesTasks,
        "office" to DikcizAppDomain.OfficeDocsPdf,
        "password_manager" to DikcizAppDomain.PasswordAuth,
        "pdf" to DikcizAppDomain.OfficeDocsPdf,
        "photos" to DikcizAppDomain.PhotoGalleryEdit,
        "podcast" to DikcizAppDomain.Podcasts,
        "radio" to DikcizAppDomain.RadioAudioRec,
        "recorder" to DikcizAppDomain.RadioAudioRec,
        "remote" to DikcizAppDomain.SmartHomeHardware,
        "scanner" to DikcizAppDomain.DeviceTools,
        "security" to DikcizAppDomain.PasswordAuth,
        "shopping" to DikcizAppDomain.RetailMarketplace,
        "smart_home" to DikcizAppDomain.SmartHomeHardware,
        "social" to DikcizAppDomain.SocialFeeds,
        "sports" to DikcizAppDomain.FitnessSports,
        "tasks" to DikcizAppDomain.NotesTasks,
        "terminal" to DikcizAppDomain.FilesDevAdmin,
        "torrent" to DikcizAppDomain.FilesDevAdmin,
        "transit" to DikcizAppDomain.TransitRideshare,
        "translate" to DikcizAppDomain.TranslationReference,
        "travel" to DikcizAppDomain.FlightsHotelsAuto,
        "utilities" to DikcizAppDomain.DeviceTools,
        "video" to DikcizAppDomain.VideoStreaming,
        "vpn" to DikcizAppDomain.VpnAdblock,
        "weather" to DikcizAppDomain.DeviceTools,
        "work" to DikcizAppDomain.OfficeDocsPdf,
    )

    /**
     * 0.116.0 canonical titles (and the common custom
     * `Money`) mapped to the Purpose bucket that covers the
     * same apps, so an existing category keeps matching
     * without a forced rename. `Kids` is deliberately
     * absent: an audience has no single-purpose equivalent,
     * and its members split by what each app does. `AI`
     * maps through the general-assistant domain and `Auto`
     * through flights/hotels/auto; both are approximations
     * for title matching only, never a relabelling of the
     * owner's category.
     */
    val LEGACY_TITLE_EQUIVALENTS: Map<String, String> = mapOf(
        "ai" to "Productivity",
        "auto" to "Travel & Transit",
        "dev" to "Utilities & Control",
        "finance" to "Finance",
        "food" to "Food & Dining",
        "games" to "Games",
        "health" to "Health & Fitness",
        "home" to "Utilities & Control",
        "media" to "Media",
        "money" to "Finance",
        "photos" to "Photos & Camera",
        "productivity" to "Productivity",
        "reading" to "Reading & Learning",
        "security" to "Security & Privacy",
        "shopping" to "Shopping",
        "social" to "Social",
        "system" to "Utilities & Control",
        "travel" to "Travel & Transit",
    )

    /** Purpose bucket covering a legacy category [title], if any. */
    fun legacyTitleEquivalent(title: String): String? =
        LEGACY_TITLE_EQUIVALENTS[title.trim().lowercase()]
}
