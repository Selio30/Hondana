package dev.hondana.app.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class SpanishTextTest {

    private fun assertSaid(vararg cases: Pair<String, String>) = cases.forEach { (written, said) -> assertEquals(said, SpanishText.spell(written)) }

    @Test fun `las cifras se dicen con letras`() = assertSaid(
        "Tenía 12 años." to "Tenía doce años.",
        "Era 1995." to "Era mil novecientos noventa y cinco.",
        "0, 16, 30, 31, 100, 101, 999" to "cero, dieciséis, treinta, treinta y uno, cien, ciento uno, novecientos noventa y nueve",
        "2024" to "dos mil veinticuatro",
        "1.000.000 y 2.500.000" to "un millón y dos millones quinientos mil",
        "El agente 007" to "El agente cero cero siete",
        "Nivel 3: +5 de fuerza" to "Nivel tres: más cinco de fuerza",
        "Nv99 y 3D" to "Nv noventa y nueve y tres D",
    )

    @Test fun `concuerdan con lo que se cuenta`() = assertSaid(
        "21 años, 21 monedas y 21 veces" to "veintiún años, veintiuna monedas y veintiuna veces",
        "El 21 de mayo" to "El veintiuno de mayo",
        "1 año, 1 hora y 1 vez" to "un año, una hora y una vez",
        "200 monedas, 200 soldados y 200 días" to "doscientas monedas, doscientos soldados y doscientos días",
        "3.500 monedas" to "tres mil quinientas monedas",
        "3,500 oros" to "tres mil quinientos oros",
        "21.000 soldados" to "veintiún mil soldados",
        "Llegaron 31 después" to "Llegaron treinta y uno después",
    )

    @Test fun `horas, porcentajes, dinero, grados y medidas`() = assertSaid(
        "Son las 10:30." to "Son las diez y media.",
        "a la 1:15, a las 21:05 y a las 8:00" to "a la una y cuarto, a las veintiuna y cinco y a las ocho",
        "El 25% del total, el 3,5 %" to "El veinticinco por ciento del total, el tres coma cinco por ciento",
        "875 €, 1 € y $100" to "ochocientos setenta y cinco euros, un euro y cien dólares",
        "a -5 °C y a 30°." to "a menos cinco grados y a treinta grados.",
        "a 5 km, a 1 km, a 120 km/h" to "a cinco kilómetros, a un kilómetro, a ciento veinte kilómetros por hora",
        "HP: 35/100" to "hache pe: treinta y cinco de cien",
        "de 10-12 años" to "de diez a doce años",
    )

    @Test fun `ordinales y números romanos`() = assertSaid(
        "el 1.º, la 2ª y el 3.er piso" to "el primero, la segunda y el tercer piso",
        "Capítulo XIV" to "Capítulo catorce",
        "Volumen I" to "Volumen uno",
        "siglo XIX" to "siglo diecinueve",
        "Felipe II y Luis XIV" to "Felipe segundo y Luis catorce",
        "I y V" to "I y V",
    )

    @Test fun `abreviaturas y siglas`() = assertSaid(
        "El Sr. Tanaka y la Dra. Sato" to "El señor Tanaka y la doctora Sato",
        "el n.º 7" to "el número siete",
        "pan, queso, etc., y vino" to "pan, queso, etcétera, y vino",
        "Un NPC, dos NPCs y un VRMMORPG" to "Un ene pe ce, dos ene pe ce y un uve erre eme eme o erre pe ge",
        "LA ESPADA DEL REY OSCURO" to "LA ESPADA DEL REY OSCURO",
        "La OTAN y la ONU" to "La OTAN y la ONU",
    )
}
