package io.github.y0dev.socialfirewall

import io.github.y0dev.socialfirewall.model.SocialFirewallPolicy
import io.github.y0dev.socialfirewall.pin.ParentPin
import io.github.y0dev.socialfirewall.pin.ParentPin.Status
import io.github.y0dev.socialfirewall.storage.FilePolicyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ParentPinTest {
    @get:Rule
    val folder = TemporaryFolder()
    private lateinit var file: File
    private var now = 1_000_000L

    @Before
    fun setUp() {
        file = File(folder.root, "pin")
    }

    @Test
    fun nothingIsAcceptedBeforeThePinIsSet() {
        assertEquals(Status.NOT_SET, pin().getStatus())
        listOf("", "0000", "1234").forEach { assertFalse(pin().check(it)) }
    }

    @Test
    fun pinSurvivesARestart() {
        pin().set("4821")
        assertEquals(Status.READY, pin().getStatus())
        assertTrue(pin().check("4821"))
        listOf("4822", "", "04821", "4821 ").forEach { assertFalse(it, pin().check(it)) }
    }

    @Test
    fun newPinReplacesTheOldOne() {
        pin().set("4821")
        pin().set("73519")
        assertFalse(pin().check("4821"))
        assertTrue(pin().check("73519"))
    }

    @Test
    fun pinIsNotSavedAsText() {
        pin().set("4821")
        val first = file.readText()
        assertFalse(first.lines().any { it.substringAfter('=') == "4821" })
        pin().set("4821")
        assertFalse("The salt should change", hash(first) == hash(file.readText()))
    }

    @Test
    fun wrongPinsLockEvenAfterARestart() {
        pin().set("4821")
        fail(4)
        assertEquals(0, pin().getLockedForMs())
        fail(1)
        assertEquals(MINUTE, pin().getLockedForMs())
        assertFalse("The right PIN has to wait too", pin().check("4821"))

        now += MINUTE - 1
        assertFalse(pin().check("4821"))
        now += 1
        fail(1)
        assertEquals(2 * MINUTE, pin().getLockedForMs())
        now += 2 * MINUTE
        assertTrue(pin().check("4821"))
        fail(4)
        assertEquals("A success starts the count again", 0, pin().getLockedForMs())
    }

    @Test
    fun attemptsDuringTheLockDoNotExtendIt() {
        pin().set("4821")
        fail(50)
        assertEquals(MINUTE, pin().getLockedForMs())
    }

    @Test
    fun lockIsNeverLongerThanAnHour() {
        pin().set("4821")
        repeat(100) {
            fail(1)
            now += pin().getLockedForMs()
        }
        fail(1)
        assertEquals(60 * MINUTE, pin().getLockedForMs())
        now = 0 // the clock was reset
        assertEquals(60 * MINUTE, pin().getLockedForMs())
    }

    @Test
    fun damagedPinStaysLocked() {
        pin().set("4821")
        val text = file.readText()
        listOf("", "garbage", text.replace("failures=0", "failures=-9")).forEach {
            file.writeText(it)
            assertDamaged()
        }
    }

    @Test
    fun fileFromAnotherDeviceIsRejected() {
        ParentPin(file, key(2)).set("0000")
        assertDamaged()
    }

    @Test
    fun policyFileIsNotAPinFile() {
        FilePolicyStore(file, key(1)).save(SocialFirewallPolicy())
        assertDamaged()
    }

    @Test
    fun invalidPins() {
        listOf("", "123", "123456789", "12a4", " 1234", "١٢٣٤").forEach {
            assertFalse(it, ParentPin.isValid(it))
            assertTrue(it, runCatching { pin().set(it) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertTrue(ParentPin.isValid("1234"))
        assertTrue(ParentPin.isValid("12345678"))
        assertEquals(Status.NOT_SET, pin().getStatus())
    }

    private fun assertDamaged() {
        assertEquals(Status.DAMAGED, pin().getStatus())
        assertRejected("check") { pin().check("0000") }
        assertRejected("set") { pin().set("0000") }
        assertRejected("lock") { pin().getLockedForMs() }
    }

    private fun fail(times: Int) = repeat(times) { assertFalse(pin().check("0000")) }

    private fun hash(text: String) = text.lines().single { it.startsWith("hash=") }

    /** Always a new instance, like after a restart */
    private fun pin() = ParentPin(file, key(1)) { now }

    private companion object {
        const val MINUTE = 60_000L
    }
}
