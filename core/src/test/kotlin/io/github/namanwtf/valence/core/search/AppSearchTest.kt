package io.github.namanwtf.valence.core.search

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppSearchTest {
    private val apps = listOf(
        "Maps", "Google Maps", "Gmail", "Google Play Store", "YouTube", "YouTube Music", "WhatsApp", "Settings",
        "Calculator", "Calendar", "Camera", "Clock", "Chrome", "Photos", "Messages", "Phone", "Spotify", "Café Bazaar",
        "Samsung Notes", "Note8 Tools", "HBOMax", "Contacts", "Files by Google", "Play Games", "Snapchat",
    )
    private val search = AppSearch(apps.map { Candidate(it, value = it) })

    private fun labels(query: String, s: AppSearch<String> = search) = s.search(query).map { it.value }
    private fun top(query: String) = labels(query).firstOrNull()
    private fun ranges(label: String, query: String) =
        AppSearch(listOf(Candidate(label, value = label))).search(query).single().ranges

    @Test fun blankQueryFindsNothing() {
        assertEquals(emptyList(), search.search(""))
        assertEquals(emptyList(), search.search("   \t"))
        assertEquals(emptyList(), search.search("..."))
    }

    @Test fun exactBeatsPrefixAndWordPrefix() = assertEquals(listOf("Maps", "Google Maps"), labels("maps"))

    @Test fun labelPrefix() {
        assertEquals("Calculator", top("calcu"))
        assertEquals(listOf("Calendar", "Calculator"), labels("cal").take(2)) // shorter first, then alphabetical
    }

    @Test fun wordPrefixOnAnyWord() {
        assertEquals("Google Play Store", top("store"))
        assertEquals(listOf("Play Games", "Google Play Store"), labels("play"))
        assertEquals("WhatsApp", top("app")) // camelCase word start
    }

    @Test fun wordsOfTheQueryMatchWordsInOrder() = assertEquals("Google Play Store", top("go pl st"))

    @Test fun initials() {
        assertEquals(listOf("Gmail", "Google Maps"), labels("gm").take(2)) // a label prefix still ranks first
        assertEquals("YouTube", top("yt"))
        assertEquals("Google Play Store", top("gps"))
        assertEquals("YouTube Music", top("ytm"))
    }

    @Test fun substring() {
        assertEquals("Snapchat", top("chat"))
        assertEquals("Spotify", top("tif"))
    }

    @Test fun fuzzySubsequence() {
        assertEquals("Calculator", top("clcltr"))
        assertEquals("Google Play Store", top("plystr"))
    }

    @Test fun scatteredSubsequenceOnlyAcrossWordStarts() {
        val s = AppSearch(listOf(Candidate("Microsoft Outlook Express", value = 1), Candidate("Calculator", value = 2)))
        assertEquals(listOf(1), s.search("miex").map { it.value }) // span 18 > 3 x 4, but "mi" and "ex" start words
        assertEquals(emptyList(), s.search("mtkp")) // as scattered, mid-word
        assertEquals(listOf(1), s.search("cr").map { it.value }) // "Microsoft" has "cr"; in "Calculator" it spans 7 > 3 x 2
    }

    @Test fun oneTypoForLongerQueries() {
        assertEquals("Gmail", top("gmial")) // swap
        assertEquals("Spotify", top("spottify")) // insertion
        assertEquals("Settings", top("sertings")) // substitution
        assertEquals("Calculator", top("calcuator")) // deletion
        assertEquals("Maps", top("maos"))
        assertEquals(emptyList(), labels("mqp")) // too short for a typo
        assertEquals(emptyList(), labels("gxyil")) // two edits
    }

    @Test fun tiersRankInOrder() {
        val s = AppSearch(listOf("axxb", "xabx", "a x b", "abx", "x ab", "ab").map { Candidate(it, value = it) })
        assertEquals(listOf("ab", "abx", "x ab", "a x b", "xabx", "axxb"), labels("ab", s))
        val t = AppSearch(listOf("Settings x", "Setings", "Settings").map { Candidate(it, value = it) })
        assertEquals(listOf("Settings", "Settings x", "Setings"), labels("settings", t)) // exact, prefix, typo
    }

    @Test fun diacriticsAndCase() {
        assertEquals("Café Bazaar", top("cafe"))
        assertEquals("Café Bazaar", top("CAFÉ"))
        val s = AppSearch(listOf(Candidate("Café Ölçü", value = 1))) // decomposed input
        assertEquals(listOf(1), s.search("cafe olcu").map { it.value })
        assertEquals(listOf(0..4), s.search("café").single().ranges) // the combining mark is highlighted with its e
    }

    @Test fun nonLatinScripts() {
        val s = AppSearch(listOf("हिन्दी समाचार", "微信", "支付宝", "カメラ", "카카오톡").map { Candidate(it, value = it) })
        assertEquals(listOf("हिन्दी समाचार"), labels("समाचार", s))
        assertEquals(listOf("हिन्दी समाचार"), labels("न्दी", s))
        assertEquals(listOf("微信"), labels("信", s)) // one ideograph is a word: it still matches mid-label
        assertEquals(listOf("支付宝"), labels("付宝", s))
        assertEquals(listOf("カメラ"), labels("メラ", s))
        assertEquals(listOf("카카오톡"), labels("오톡", s))
    }

    @Test fun keywordsRankBelowLabels() {
        val s = AppSearch(
            listOf(
                Candidate("Maps", listOf("com.google.android.apps.maps"), "maps"),
                Candidate("Android Auto", listOf("com.google.android.projection.gearhead"), "auto"),
                Candidate("Dandroid Player", value = "dandroid"),
            ),
        )
        assertEquals(listOf("auto", "dandroid"), s.search("android").map { it.value }) // "android" is no keyword word
        assertEquals(listOf("maps"), s.search("maps").map { it.value })
        val hit = s.search("gearhead").single()
        assertEquals("auto", hit.value)
        assertEquals(emptyList(), hit.ranges)
    }

    @Test fun highlightRanges() {
        assertEquals(listOf(0..2), ranges("Maps", "map"))
        assertEquals(listOf(7..10), ranges("Google Maps", "maps"))
        assertEquals(listOf(0..0, 7..7), ranges("Google Maps", "gm"))
        assertEquals(listOf(0..0, 3..3), ranges("YouTube", "yt"))
        assertEquals(listOf(0..5, 7..7), ranges("Google Maps", "googlem")) // the space is not highlighted
        assertEquals(listOf(0..0, 2..3, 5..5, 7..7, 9..9), ranges("Calculator", "clcltr"))
        assertEquals(listOf(7..8, 12..13), ranges("Google Play Store", "plst"))
        assertEquals(listOf(0..4), ranges("Gmail", "gmial"))
        assertEquals(listOf(4..7), ranges("Snapchat", "chat"))
    }

    @Test fun limitAndTies() {
        val s = AppSearch(listOf("Bb", "Ba", "B", "Bcc").map { Candidate(it, value = it) })
        assertEquals(listOf("B", "Ba", "Bb", "Bcc"), labels("b", s))
        assertEquals(listOf("B", "Ba"), s.search("b", limit = 2).map { it.value })
        assertEquals(emptyList(), s.search("b", limit = 0))
    }

    @Test fun fastEnoughForEveryKeystroke() {
        val random = Random(42)
        val words = listOf(
            "google", "maps", "play", "store", "music", "photo", "camera", "note", "cloud", "drive", "chat", "mail",
            "bank", "pay", "fit", "news", "weather", "clock", "calendar", "files", "scanner", "video", "editor", "radio",
            "café", "taxi", "food", "shop", "book", "reader", "games", "tv", "smart", "home", "Pro", "Lite", "Plus",
        )
        val candidates = List(500) { n ->
            val label = List(1 + random.nextInt(3)) { words.random(random).replaceFirstChar(Char::uppercase) }.joinToString(" ") + if (n % 7 == 0) "${n % 10}" else ""
            Candidate(label, listOf("com.example.${label.lowercase().replace(' ', '.')}"), n)
        }
        val s = AppSearch(candidates)
        val queries = List(200) { n ->
            val w = words.random(random).lowercase()
            when (n % 5) {
                0 -> w.take(1 + random.nextInt(w.length))
                1 -> w.filterIndexed { i, _ -> i % 2 == 0 }
                2 -> w.reversed().take(3)
                3 -> if (w.length > 3) w.substring(0, 2) + w[3] + w[2] + w.substring(4) else w
                else -> "${words.random(random).first()}${words.random(random).first()}"
            }
        }
        repeat(20) { queries.forEach { q -> s.search(q) } } // warm up the JIT
        val start = System.nanoTime()
        var found = 0
        queries.forEach { q -> found += s.search(q).size }
        val averageMs = (System.nanoTime() - start) / 1e6 / queries.size
        println("AppSearch: %.3f ms per query over 500 candidates (%d matches)".format(averageMs, found))
        assertTrue(found > 0)
        assertTrue(averageMs < 20.0, "average $averageMs ms per query")
    }

    private fun score(label: String, query: String) =
        AppSearch(listOf(Candidate(label, value = label))).search(query).singleOrNull()?.score ?: 0

    @Test fun shortQueriesDoNotFlood() {
        val s = AppSearch(
            listOf(
                Candidate("Phone", listOf("com.android.dialer"), "phone"),
                Candidate("Music", value = "music"),
                Candidate("Camera", value = "camera"),
            ),
        )
        assertEquals(listOf("camera"), s.search("c").map { it.value }) // no keyword "com", no substring "music"
        assertEquals(emptyList(), s.search("di")) // keywords need three characters
        assertEquals(listOf("phone"), s.search("dial").map { it.value })
        assertEquals(emptyList(), s.search("android")) // a package name word every app shares
        assertEquals(emptyList(), s.search("com"))
    }

    @Test fun compatibilityAndLetterFolding() {
        assertTrue(score("Işık", "isik") >= 900)
        assertTrue(score("Łódź", "lodz") >= 900)
        assertTrue(score("Straße", "strasse") >= 900)
        assertTrue(score("Oﬃce", "office") >= 900)
        assertTrue(score("ＡＢＣ", "abc") >= 900)
        assertTrue(score("Ærø Œuvre Þing Đà", "aero oeuvre thing da") >= 900)
        assertTrue(score("مُحَمَّد", "محمد") >= 900) // harakat
        assertTrue(score("عـربي", "عربي") >= 900) // tatweel
        assertTrue(score("שָׁלוֹם", "שלום") >= 900) // Hebrew points
        assertEquals(listOf(0..1), ranges("Oﬃce", "off")) // the ligature is one highlighted character
    }

    @Test fun keywordsNeverOutrankALabel() {
        val s = AppSearch(listOf(Candidate("Zed", listOf("sertings"), "keyword"), Candidate("Settings", value = "label")))
        assertEquals(listOf("label", "keyword"), s.search("sertings").map { it.value }) // label typo beats keyword exact
    }

    @Test fun typoKeepsTheFirstLetter() {
        val s = AppSearch(listOf(Candidate("Camera", value = 1), Candidate("Games", value = 2)))
        assertEquals(listOf(2), s.search("game").map { it.value })
        assertEquals(listOf(1), s.search("cmaera").map { it.value })
    }

    @Test fun longQueriesAndLabelsAreCapped() {
        val long = "x".repeat(64)
        assertEquals(1000, score(long, "x".repeat(10_000))) // the query is cut to 64 characters
        val label = "q" + "z".repeat(200) + " word"
        assertEquals(0, score(label, "wrd")) // fuzzy and typo look at the first 128 characters only
        assertEquals(0, score(label, "wodr"))
        assertTrue(score(label, "wor") >= 700)
    }

    @Test fun highlightsWholeGraphemes() {
        assertEquals(listOf(7..9), ranges("हिन्दी समाचार", "सम")) // मा is one grapheme
        assertEquals(listOf(0..1), ranges("e\u0301clair", "e"))
    }
}
