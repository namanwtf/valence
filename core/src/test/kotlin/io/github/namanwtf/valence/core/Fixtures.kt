package io.github.namanwtf.valence.core

import kotlin.test.assertEquals

fun app(n: Int) = AppKey("com.example.app$n/.Main")

fun counter(): () -> String {
    var i = 0
    return { "i${++i}" }
}

fun assertConsistent(doc: HomeDoc) {
    assertEquals(emptyList(), GridEngine.problems(doc))
    assertEquals(doc, HomeEdits { error("a consistent document needs no new ids") }.repair(doc), "repair leaves it as it is")
    val shown = ScreenClass.entries.flatMap { doc.screen(it).itemIds() }.toSet()
    assertEquals(shown, doc.items.keys, "items map holds exactly what the screens show")
}
