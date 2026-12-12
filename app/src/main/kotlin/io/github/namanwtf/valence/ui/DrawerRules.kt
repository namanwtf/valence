package io.github.namanwtf.valence.ui

import java.text.Normalizer

/** The drawer's letter rail, worked out from the labels in the order the drawer shows them. */
object DrawerRules {
    /** The rail's letter for [label]: its first letter, without accents, in capitals; "#" for a digit or a sign. */
    fun letter(label: String): String {
        val first = label.trim().firstOrNull() ?: return "#"
        val base = Normalizer.normalize(first.toString(), Normalizer.Form.NFD).first()
        return if (base.isLetter()) base.uppercaseChar().toString() else "#"
    }

    /** Each letter once, in the order the list shows them, with the index of its first label. */
    fun letters(labels: List<String>): List<Pair<String, Int>> {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, Int>>()
        labels.forEachIndexed { i, l -> letter(l).let { if (seen.add(it)) out += it to i } }
        return out
    }

    /** The rail is shown only for a list long enough to need it: more than eight rows of [columns]. */
    fun showRail(count: Int, columns: Int): Boolean = count > columns * 8
}
