package id.co.alphanusa.perisaipilot.core.drone.sim

import id.co.alphanusa.perisaipilot.core.aipilot.StickCommand
import id.co.alphanusa.perisaipilot.core.model.FlightStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimWorldTest {
    private fun airborneWorld(): SimWorld = SimWorld().apply {
        takeOff()
        repeat(60) { step(0.1f, StickCommand.HOVER) }
    }

    @Test
    fun `lepas landas sampai ketinggian lalu hover`() {
        val world = airborneWorld()
        assertEquals(FlightStatus.HOVERING, world.status)
        assertEquals(SimWorld.TAKEOFF_ALTITUDE, world.altitude, 0.2f)
    }

    @Test
    fun `perintah diabaikan saat masih di darat`() {
        val world = SimWorld()
        repeat(20) { world.step(0.1f, StickCommand(forwardMps = 2f, yawRateDps = 30f)) }
        assertEquals(0f, world.yawDeg, 0.001f)
        assertEquals(-9f, world.y, 0.001f)
    }

    @Test
    fun `titik tepat di depan kamera jatuh di tengah horizontal`() {
        val world = airborneWorld()
        val p = world.project(world.x, world.y + 10f, world.altitude)!!
        assertEquals(world.imageWidth / 2f, p.u, 0.5f)
        assertNull(world.project(world.x, world.y - 10f, 0f)) // di belakang kamera
    }

    @Test
    fun `putar kanan menggeser orang di depan ke kiri gambar`() {
        val world = airborneWorld()
        val person = world.people.first().apply {
            x = world.x
            y = world.y + 8f
            speedMps = 0f
        }
        val before = world.personBox(person)!!.centerX
        repeat(5) { world.step(0.1f, StickCommand(yawRateDps = 30f)) }
        person.x = world.x
        person.y = world.y + 8f
        val after = world.personBox(person)
        assertNotNull(after)
        assertTrue("sebelum=$before sesudah=${after!!.centerX}", after.centerX < before)
    }

    @Test
    fun `maju mendekat membuat kotak orang membesar`() {
        val world = airborneWorld()
        val person = world.people.first()
        world.people.forEach { it.speedMps = 0f }
        person.x = world.x
        person.y = world.y + 12f
        val far = world.personBox(person)!!.height
        world.y += 5f
        val near = world.personBox(person)!!.height
        assertTrue(near > far)
    }

    @Test
    fun `some_people_run_fast`() {
        val world = SimWorld(random = kotlin.random.Random(11))
        var fastest = 0f
        repeat(1_200) {
            world.step(0.1f, StickCommand.HOVER)
            fastest = maxOf(fastest, world.people.maxOf { it.speedMps })
        }
        assertTrue("tercepat=$fastest", fastest >= 3f)
        assertTrue("tercepat=$fastest", fastest <= 5f)
    }

    @Test
    fun `everyone_has_pants_and_two_people_dress_alike`() {
        val people = SimWorld().people
        val outfits = people.map { it.shirtColor to it.pantsColor }
        assertTrue(outfits.size > outfits.toSet().size)
        assertTrue(people.any { it.pantsColor != people.first().pantsColor })
    }
}
