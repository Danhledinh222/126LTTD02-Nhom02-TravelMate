package com.example.travelmate

import com.example.travelmate.domain.validation.AuthValidation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Password policy is pure Kotlin and does not need Android auth-store initialization. */
class AuthValidationTest {
    @Test
    fun passwordRequiresAtLeastEightCharactersWithALetterAndADigit() {
        assertTrue(AuthValidation.validPassword("TravelMate123"))
        assertTrue(AuthValidation.validPassword("abcdefg1"))
        assertFalse(AuthValidation.validPassword("abcdef1"))
        assertFalse(AuthValidation.validPassword("short1"))
        assertFalse(AuthValidation.validPassword("onlyletters"))
        assertFalse(AuthValidation.validPassword("12345678"))
        assertFalse(AuthValidation.validPassword(""))
    }
}