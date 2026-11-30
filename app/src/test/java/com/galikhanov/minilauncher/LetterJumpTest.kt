package com.galikhanov.minilauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class LetterJumpTest {

    private val labels = listOf("1942", "Alleyway", "asteroids", "Batman", "Bomberman", "Castlevania")

    @Test
    fun nextGoesToTheFirstRowOfTheNextLetter() {
        assertEquals(1, letterJump(labels, 0, 1))
        assertEquals(3, letterJump(labels, 1, 1))
        assertEquals(3, letterJump(labels, 2, 1))
    }

    @Test
    fun caseIsIgnored() {
        assertEquals(0, letterJump(labels, 2, -1))
    }

    @Test
    fun previousGoesToTheFirstRowOfThePreviousLetter() {
        assertEquals(1, letterJump(labels, 4, -1))
        assertEquals(3, letterJump(labels, 5, -1))
        assertEquals(0, letterJump(labels, 1, -1))
    }

    @Test
    fun theEndsHold() {
        assertEquals(0, letterJump(labels, 0, -1))
        assertEquals(5, letterJump(labels, 5, 1))
        assertEquals(0, letterJump(emptyList(), 0, 1))
    }
}
