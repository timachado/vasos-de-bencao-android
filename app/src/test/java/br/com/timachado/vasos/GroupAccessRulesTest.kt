package br.com.timachado.vasos

import org.junit.Assert.*
import org.junit.Test

class GroupAccessRulesTest {
    @Test fun inviteSupportsCopyWithDashesOrSpaces(){
        val token="0123456789abcdef0123456789abcdef"
        assertEquals(token,normalizeInvite("01234567-89ABCDEF-01234567 89ABCDEF"))
        assertTrue(validInvite(token))
        assertFalse(validInvite("01234567"))
        assertFalse(validInvite(token.replace('f','z')))
    }
    @Test fun loginRulesMatchServer(){
        assertTrue(validUsername("Joao.123"))
        assertFalse(validUsername("João"))
        assertFalse(validUsername(".joao"))
        assertFalse(validUsername("joao-"))
        assertFalse(validUsername("ab"))
        assertEquals("joao.123@vasos.invalid",loginAddress(" Joao.123 "))
        assertEquals("admin@example.org",loginAddress("admin@example.org"))
    }
    @Test fun passwordByteLimit(){
        assertTrue(validEnrollmentPassword("uma senha"))
        assertFalse(validEnrollmentPassword("curta"))
        assertFalse(validEnrollmentPassword("é".repeat(37)))
        assertTrue(validEnrollmentPassword("a".repeat(72)))
    }
}

