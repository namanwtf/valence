package io.github.namanwtf.valence.core

import kotlin.test.assertEquals

fun app(n: Int) = AppKey("com.example.app$n/.Main")

fun counter(): () -> String {
    var i = 0
    return { "i${++i}" }
}

fun assertConsistent(doc: HomeDoc) {
    for (c in ScreenClass.entries) assertEquals(emptyList(), GridEngine.problems(doc.screen(c)), "$c")
    val shown = ScreenClass.entries.flatMap { doc.screen(it).itemIds() }.toSet()
    assertEquals(shown, doc.items.keys, "items map holds exactly what the screens show")
}
