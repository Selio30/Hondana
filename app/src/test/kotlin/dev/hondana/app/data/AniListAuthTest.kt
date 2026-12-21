package dev.hondana.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AniListAuthTest {
    @Test fun `token del fragmento de la redireccion`() {
        assertEquals("abc.def", AniListLoginCoordinator.tokenFromFragment("access_token=abc.def&token_type=Bearer&expires_in=31536000"))
        assertNull(AniListLoginCoordinator.tokenFromFragment("error=access_denied"))
        assertNull(AniListLoginCoordinator.tokenFromFragment(null))
    }

    @Test fun `id de AniList en un enlace`() {
        assertEquals(30002L, AniListLoginCoordinator.idFromUrl("https://anilist.co/manga/30002/Berserk/"))
        assertNull(AniListLoginCoordinator.idFromUrl("https://myanimelist.net/manga/2"))
    }
}
