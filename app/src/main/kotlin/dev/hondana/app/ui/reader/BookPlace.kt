@file:OptIn(ExperimentalReadiumApi::class)

package dev.hondana.app.ui.reader

import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator

// Por dónde se va en una novela, dicho con las primeras palabras de la página. Readium solo da un porcentaje, y al cambiar la letra o girar
// el móvil el libro se reparte en otras páginas y ese porcentaje cae en una distinta. Las palabras siguen estando en la suya.

/**
 * El sitio que se ve, con sus primeras palabras. Las de [kept] se conservan mientras sigan a la vista: si no, cada cambio de letra
 * retrocedería un poco. null: no se sabe.
 */
internal suspend fun EpubNavigatorFragment.readingPlace(kept: Locator?, scroll: Boolean, scope: CoroutineScope): Locator? {
    repeat(ATTEMPTS) {
        val here = currentLocator.value
        val script = firstWordsScript(here.locations.progression ?: 0.0, scroll, kept?.takeIf { it.href == here.href }?.text)
        when (val words = ask(scope) { evaluateJavascript(script) }?.let(FirstWords::parse)) {
            is FirstWords.Found -> return here.copy(text = words.text)
            // Una ilustración a toda página: se recuerda la propia imagen.
            FirstWords.None -> visibleLocator(scope)?.let { shown ->
                return here.copy(
                    locations = here.locations.copy(otherLocations = here.locations.otherLocations + shown.locations.otherLocations),
                    text = Locator.Text(highlight = ""),
                )
            }
            FirstWords.Moving, null -> Unit
        }
        delay(WAIT_MS / 2)
    }
    return null
}

/** Lo primero que se ve en pantalla: un párrafo o una imagen, enteros aunque empiecen en la página de antes. null: no se sabe. */
internal suspend fun EpubNavigatorFragment.visibleLocator(scope: CoroutineScope): Locator? {
    repeat(ATTEMPTS) {
        ask(scope) { firstVisibleElementLocator() }?.let { return it }
        delay(WAIT_MS / 2)
    }
    return null
}

/** Recién abierto el libro la página puede no contestar nunca, y Readium no deja cancelar esa espera: se pregunta aparte y con un límite. */
private suspend fun <T> ask(scope: CoroutineScope, question: suspend () -> T?): T? {
    val answer = scope.async { runCatchingCancellable { question() }.getOrNull() }
    return withTimeoutOrNull(WAIT_MS) { answer.await() }
}

internal sealed interface FirstWords {
    data class Found(val text: Locator.Text) : FirstWords
    /** No hay texto en la página. */
    data object None : FirstWords
    /** La página aún no está donde dice Readium. */
    data object Moving : FirstWords

    companion object {
        /** Lo que contesta [firstWordsScript]. */
        fun parse(answer: String): FirstWords? = when (val value = runCatching { JSONTokener(answer).nextValue() }.getOrNull()) {
            is JSONObject -> Found(Locator.Text(before = value.optString("before"), highlight = value.optString("highlight"), after = value.optString("after")))
            JSONObject.NULL -> None
            MOVING -> Moving
            else -> null
        }
    }
}

private const val MOVING = "moving"

/**
 * Busca la primera letra que se ve en la página y contesta con lo que hay desde ella. [progression] es por dónde dice Readium que va el
 * archivo: recién abierto, la página puede estar aún al principio.
 */
private fun firstWordsScript(progression: Double, scroll: Boolean, kept: Locator.Text?): String = """
    (function(scroll, progression, before, words) {
        var page = document.scrollingElement, w = window.innerWidth, h = window.innerHeight;
        var away = scroll ? page.scrollTop - progression * page.scrollHeight : page.scrollLeft - progression * page.scrollWidth;
        if (Math.abs(away) > (scroll ? h : w) / 2) return '$MOVING';
        var nodes = [], starts = [], text = '', range = document.createRange(), node, i;
        var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
        while ((node = walker.nextNode())) { nodes.push(node); starts.push(text.length); text += node.data; }
        function lines(node, from, to) {
            range.setStart(node, from); range.setEnd(node, to);
            return Array.from(range.getClientRects()).filter(function(r) { return r.width > 0 && r.height > 0; });
        }
        function past(r) { return scroll ? r.bottom <= 1 : r.right <= 1; }
        function seen(r) { return !past(r) && (scroll ? r.top < h - 1 : r.left < w - 1); }
        function answer(start) {
            while (start < text.length && !text[start].trim()) start++;
            return {
                before: text.substring(Math.max(0, start - $CONTEXT), start),
                highlight: text.substring(start, start + $WORDS),
                after: text.substring(start + $WORDS, start + $WORDS + $CONTEXT)
            };
        }
        var known = words ? text.indexOf(before + words) : -1;
        if (known >= 0) {
            known += before.length;
            for (i = nodes.length - 1; i > 0 && starts[i] > known;) i--;
            if (lines(nodes[i], known - starts[i], known - starts[i] + 1).some(seen)) return answer(known);
        }
        for (i = 0; i < nodes.length; i++) {
            node = nodes[i];
            if (!node.data.trim() || !lines(node, 0, node.length).some(seen)) continue;
            var low = 0, high = node.length - 1;
            while (low < high) {
                var middle = (low + high) >> 1;
                if (lines(node, 0, middle + 1).every(past)) low = middle + 1; else high = middle;
            }
            return answer(starts[i] + low);
        }
        return null;
    })($scroll, $progression, ${JSONObject.quote(kept?.before.orEmpty())}, ${JSONObject.quote(kept?.highlight.orEmpty())});
""".trimIndent()

/** Letras con las que se busca el sitio, y las de los lados, por si se repiten en el capítulo. */
private const val WORDS = 120
private const val CONTEXT = 40

private const val ATTEMPTS = 4
private const val WAIT_MS = 400L
