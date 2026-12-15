package dev.searchlight.lookout.search

import android.content.pm.ApplicationInfo

data class AppCategory(
    val id: String,
    val title: String,
    val keywords: List<String>,
    val androidCats: Set<Int>,
    val hints: List<String>,
) {
    fun contains(app: AppEntry): Boolean {
        if (app.androidCategory in androidCats) return true
        val p = app.pkg.lowercase()
        val l = app.compact
        return hints.any { p.contains(it) || l.contains(it) }
    }

    fun matchesQuery(q: String): Boolean =
        q.length >= 3 && keywords.any { it.startsWith(q) || q == it }
}

object Categories {
    val all = listOf(
        AppCategory("music", "Music & audio", listOf("music", "audio", "songs", "podcasts", "radio"),
            setOf(ApplicationInfo.CATEGORY_AUDIO),
            listOf("spotify", "music", "soundcloud", "pandora", "deezer", "tidal", "podcast", "audible", "shazam", "radio", "pocketcasts", "bandcamp")),
        AppCategory("video", "Video & TV", listOf("video", "movies", "tv", "watch", "streaming"),
            setOf(ApplicationInfo.CATEGORY_VIDEO),
            listOf("youtube", "netflix", "primevideo", "hulu", "disney", "hbo", "twitch", "plex", "vlc", "crunchyroll", "paramount", "peacock")),
        AppCategory("pay", "Pay & money", listOf("pay", "payments", "bank", "banking", "money", "finance", "wallet", "cash", "crypto"),
            emptySet(),
            listOf("pay", "wallet", "bank", "paypal", "venmo", "cash", "revolut", "monzo", "chase", "wise", "coinbase", "finance", "money", "klarna", "zelle", "barclays", "hsbc", "starling")),
        AppCategory("maps", "Maps & travel", listOf("maps", "navigation", "directions", "travel", "transit", "ride", "taxi", "flights", "hotels"),
            setOf(ApplicationInfo.CATEGORY_MAPS),
            listOf("maps", "waze", "uber", "lyft", "transit", "citymapper", "airbnb", "booking", "trip", "expedia", "bolt", "trainline", "airline")),
        AppCategory("social", "Social", listOf("social", "friends", "feed"),
            setOf(ApplicationInfo.CATEGORY_SOCIAL),
            listOf("instagram", "facebook", "twitter", "threads", "reddit", "snapchat", "tiktok", "musically", "linkedin", "bluesky", "mastodon", "pinterest", "tumblr")),
        AppCategory("chat", "Messages & calls", listOf("chat", "messages", "messaging", "sms", "text", "calls", "phone"),
            emptySet(),
            listOf("whatsapp", "telegram", "signal", "messenger", "messaging", "mms", "discord", "slack", "sms", "messages", "teams", "dialer", "skype", "viber", "zoom")),
        AppCategory("photo", "Photos & camera", listOf("photos", "camera", "gallery", "pictures", "images", "editing"),
            setOf(ApplicationInfo.CATEGORY_IMAGE),
            listOf("photo", "camera", "gallery", "snapseed", "lightroom", "picsart", "vsco", "canva")),
        AppCategory("shop", "Shopping", listOf("shopping", "shop", "store", "buy", "deals"),
            emptySet(),
            listOf("amazon", "ebay", "etsy", "shop", "walmart", "target", "aliexpress", "temu", "shein", "vinted", "ikea", "argos", "costco")),
        AppCategory("food", "Food & delivery", listOf("food", "delivery", "restaurants", "eat", "order", "groceries"),
            emptySet(),
            listOf("ubereats", "doordash", "deliveroo", "grubhub", "justeat", "postmates", "starbucks", "mcdonalds", "food", "instacart", "tesco", "kfc", "dominos")),
        AppCategory("games", "Games", listOf("games", "gaming", "play"),
            setOf(ApplicationInfo.CATEGORY_GAME), listOf("game")),
        AppCategory("work", "Work & productivity", listOf("work", "office", "documents", "docs", "notes", "productivity", "email", "mail", "calendar", "tasks", "todo"),
            setOf(ApplicationInfo.CATEGORY_PRODUCTIVITY),
            listOf("docs", "sheets", "slides", "office", "notion", "keep", "notes", "gmail", "outlook", "mail", "calendar", "drive", "todo", "tasks", "dropbox", "onenote", "evernote", "obsidian", "word", "excel")),
        AppCategory("news", "News & reading", listOf("news", "reading", "books", "magazines", "comics"),
            setOf(ApplicationInfo.CATEGORY_NEWS),
            listOf("news", "kindle", "books", "reader", "pocket", "feedly", "medium", "comic", "bbc", "guardian")),
        AppCategory("health", "Health & fitness", listOf("health", "fitness", "workout", "running", "sleep", "meditation"),
            emptySet(),
            listOf("fit", "health", "strava", "peloton", "myfitnesspal", "calm", "headspace", "sleep", "workout", "garmin", "oura", "nike")),
        AppCategory("tools", "Tools & system", listOf("tools", "utilities", "system", "files", "clock", "security"),
            emptySet(),
            listOf("settings", "files", "clock", "calculator", "calc", "contacts", "launcher", "vpn", "authenticator", "keyboard", "flashlight", "recorder", "compass", "weather")),
    )

    fun forQuery(q: String): AppCategory? = all.firstOrNull { it.matchesQuery(q) }

    /** Tabs for the "/c" command: each category with its apps, plus everything else. */
    fun tabs(apps: List<AppEntry>): List<Pair<String, List<AppEntry>>> {
        val used = HashSet<String>()
        val tabs = all.mapNotNull { c ->
            val list = apps.filter { c.contains(it) }
            list.forEach { used.add(it.key) }
            if (list.isEmpty()) null else c.title to list
        }
        val other = apps.filter { it.key !in used }
        return listOf("All" to apps) + tabs + (if (other.isEmpty()) emptyList() else listOf("Other" to other))
    }
}
