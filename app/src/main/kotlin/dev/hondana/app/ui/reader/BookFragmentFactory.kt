package dev.hondana.app.ui.reader

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment

/**
 * Fábrica de fragmentos de la Activity. El navegador de Readium no tiene constructor vacío: necesita
 * el libro abierto, así que el lector instala aquí la fábrica del libro antes de mostrarlo.
 *
 * Si Android recrea el fragmento sin libro (p. ej. tras cerrar el proceso), se usa el fragmento vacío
 * de Readium; la pantalla lo sustituye en cuanto vuelve a abrir el libro.
 */
object BookFragmentFactory : FragmentFactory() {

    @Volatile var delegate: FragmentFactory? = null

    override fun instantiate(classLoader: ClassLoader, className: String): Fragment =
        if (className == EpubNavigatorFragment::class.java.name) {
            (delegate ?: EpubNavigatorFragment.createDummyFactory()).instantiate(classLoader, className)
        } else {
            super.instantiate(classLoader, className)
        }
}
