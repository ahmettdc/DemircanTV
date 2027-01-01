package com.demircantv.core

import com.demircantv.core.library.TitleYear
import kotlin.test.Test
import kotlin.test.assertEquals

class TitleYearTest {
    private fun check(raw: String, title: String, year: Int?) = assertEquals(TitleYear.Parsed(title, year), TitleYear.split(raw, thisYear = 2026))

    @Test
    fun `years come off the title in the usual forms`() {
        check("Dune (2021)", "Dune", 2021)
        check("Dune (2021) [4K]", "Dune", 2021)
        check("Dune - 2021", "Dune", 2021)
        check("Dune 2021", "Dune", 2021)
        check("Dune - 2021 [TR Dublaj]", "Dune", 2021)
        check("Blade Runner 2049 (2017)", "Blade Runner 2049", 2017)
        check("Esaret | 1994", "Esaret", 1994)
    }

    @Test
    fun `numbers that are not a release year stay in the title`() {
        check("Blade Runner 2049", "Blade Runner 2049", null)
        check("1917", "1917", null)
        check("(2019)", "(2019)", null)
        check("Dune [4K]", "Dune [4K]", null)
        check("2001: A Space Odyssey", "2001: A Space Odyssey", null)
    }
}
