package fr.hexoria.volt.ev.voice.natural

import org.junit.Assert.assertEquals
import org.junit.Test

class FrenchNumbersTest {
    @Test
    fun cardinals() {
        val expected = mapOf(
            0L to "zéro",
            1L to "un",
            16L to "seize",
            17L to "dix-sept",
            21L to "vingt et un",
            22L to "vingt-deux",
            70L to "soixante-dix",
            71L to "soixante et onze",
            77L to "soixante-dix-sept",
            80L to "quatre-vingts",
            81L to "quatre-vingt-un",
            91L to "quatre-vingt-onze",
            99L to "quatre-vingt-dix-neuf",
            100L to "cent",
            101L to "cent un",
            200L to "deux cents",
            280L to "deux cent quatre-vingts",
            300L to "trois cents",
            1000L to "mille",
            1200L to "mille deux cents",
            2000L to "deux mille",
            80_000L to "quatre-vingt mille",
            200_000L to "deux cent mille",
            1_000_000L to "un million",
            2_500_000L to "deux millions cinq cent mille",
        )
        for ((n, words) in expected) assertEquals("$n", words, FrenchNumbers.cardinal(n))
    }

    @Test
    fun navigationPhrases() {
        val cases = mapOf(
            "Batterie à 18 pour cent." to "Batterie à dix-huit pour cent.",
            "Dans 300 mètres, tournez à droite." to "Dans trois cents mètres, tournez à droite.",
            "Dans 1 200 mètres." to "Dans mille deux cents mètres.",
            "Dans 1,5 kilomètre." to "Dans un virgule cinq kilomètre.",
            "Prenez la 2e sortie." to "Prenez la deuxième sortie.",
            "Prenez la 1re sortie." to "Prenez la première sortie.",
            "Prenez la 5e sortie." to "Prenez la cinquième sortie.",
            "Prenez la 9e sortie." to "Prenez la neuvième sortie.",
            "Prenez la 4e sortie." to "Prenez la quatrième sortie.",
            "Prenez la nationale N118." to "Prenez la nationale cent dix-huit.",
            "Prenez la sortie 5, N 13, direction Caen." to
                "Prenez la sortie cinq, nationale treize, direction Caen.",
            "Prenez la sortie, D925." to "Prenez la sortie, départementale neuf cent vingt-cinq.",
            "Suivez l'A1 vers Lille." to "Suivez l'A un vers Lille.",
            "Arrivée à 14 h 05." to "Arrivée à quatorze h cinq.",
            "Tournez à gauche." to "Tournez à gauche.",
        )
        for ((input, spoken) in cases) assertEquals(spoken, FrenchNumbers.spell(input))
    }

    @Test
    fun tooLargeIsLeftAsDigits() {
        assertEquals("1234567890123", FrenchNumbers.spell("1234567890123"))
    }
}
