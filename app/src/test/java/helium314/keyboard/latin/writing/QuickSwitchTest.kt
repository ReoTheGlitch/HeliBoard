// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** a tap on a partner chooses her scene and points {her} to her */
@RunWith(RobolectricTestRunner::class)
class QuickSwitchTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val scenes = listOf(Scene("Rent", "Jake", listOf("Mia", "Dana"), "r"), Scene("Club", "Jake", listOf("Eve"), "c"),
        Scene("Beach", "Jake", listOf("Mia Rossi"), "b"))
    private val state = Scenes.State(scenes, 1, 0)

    @Test
    fun findsNames() {
        assertEquals(1, QuickSwitch.indexOf(scenes[0], " dana"))
        assertEquals(0, QuickSwitch.indexOf(scenes[2], "Mia"))
        assertEquals(0, QuickSwitch.indexOf(scenes[0], "Mia Rossi"))
        assertEquals(-1, QuickSwitch.indexOf(scenes[2], "Mia Bianchi")) // somebody else
        assertEquals(-1, QuickSwitch.indexOf(scenes[0], ""))
        assertEquals(-1, QuickSwitch.indexOf(null, "Mia"))
    }

    @Test
    fun switchesScene() {
        val dana = Partner(name = "Dana")
        assertEquals(Scenes.State(scenes, 0, 1), QuickSwitch.switched(state, dana, null))
        // her notes say which scenes, the last one is chosen, else the current one if it is hers
        val lena = Partner(name = "Lena", scenes = listOf("beach", "Club"))
        assertEquals(1, QuickSwitch.switched(state, lena, null)!!.active)
        assertEquals(2, QuickSwitch.switched(state, lena, "b")!!.active)
        assertEquals(1, QuickSwitch.switched(state, lena, "r")!!.active) // not hers any more
        assertEquals(1, QuickSwitch.switched(state.copy(active = 0), lena, null)!!.active)
        assertEquals(0, QuickSwitch.switched(state.copy(active = 0, focus = 1), lena, null)!!.focus)
        assertNull(QuickSwitch.switched(state, Partner(name = "Zoe"), null))
        assertNull(QuickSwitch.switched(Scenes.State(emptyList(), 0, 0), dana, null))
    }

    @Test
    fun knowsCurrent() {
        val mia = Partner(name = "Mia", apps = listOf("chat.a"))
        val dana = Partner(name = "Dana", apps = listOf("chat.b"))
        val all = listOf(mia, dana)
        val rent = state.copy(active = 0, focus = 0)
        assertEquals(mia, QuickSwitch.current(rent, all, "chat.a", mia.id))
        // another name was chosen since, but Dana is not in this app
        assertNull(QuickSwitch.current(rent.copy(focus = 1), all, "chat.a", mia.id))
        assertEquals(dana, QuickSwitch.current(rent.copy(focus = 1), all, "chat.b", mia.id))
        // chosen here before, whatever her apps are
        assertEquals(dana, QuickSwitch.current(rent.copy(focus = 1), all, "chat.a", dana.id))
        assertNull(QuickSwitch.current(state, all, "chat.a", mia.id))
    }

    @Test
    fun agreesWithScenePerApp() {
        Scenes.save(context, state)
        val mia = Partner(name = "Mia", scenes = listOf("Rent", "Beach"))
        val dana = Partner(name = "Dana")
        Partners.save(context, mia)
        Partners.save(context, dana)
        StoryApps.onOpen(context, "chat.a")
        assertTrue(QuickSwitch.switchTo(context, "chat.a", dana))
        // remembered at once, also without closing the panel
        StoryApps.onOpen(context, "chat.b")
        assertTrue(QuickSwitch.switchTo(context, "chat.b", mia))
        assertEquals("Rent" to 0, Scenes.load(context).let { it.scene!!.name to it.focus })
        // the same scene, but the other partner
        StoryApps.onOpen(context, "chat.a")
        assertEquals("Rent" to 1, Scenes.load(context).let { it.scene!!.name to it.focus })
        assertEquals("Dana", QuickSwitch.current(context, "chat.a")?.name)
        StoryApps.onOpen(context, "chat.b")
        // another of her scenes, chosen by hand, is the one the next time
        Scenes.save(context, Scenes.load(context).copy(active = 2, focus = 0))
        StoryApps.onClose(context, "chat.b")
        QuickSwitch.onClose(context, "chat.b")
        QuickSwitch.switchTo(context, "chat.b", dana)
        QuickSwitch.switchTo(context, "chat.b", mia)
        assertEquals("Beach", Scenes.load(context).scene!!.name)
        // no scene: it stays, but she is the one
        val zoe = Partner(name = "Zoe").also { Partners.save(context, it) }
        assertFalse(QuickSwitch.switchTo(context, "chat.b", zoe))
        assertEquals("Beach", Scenes.load(context).scene!!.name)
        assertEquals("Zoe", QuickSwitch.current(context, "chat.b")?.name)
    }

    @Test
    fun sameNames() {
        assertTrue(Names.isSame("mia", "Mia Rossi") && Names.isSame("Mia Rossi (mom)", "Mia Rossi"))
        assertFalse(Names.isSame("Mia Rossi", "Mia Lopez") || Names.isSame("The boss", "The neighbor") || Names.isSame("Mia", "Miami") || Names.isSame("", ""))
        assertEquals(listOf("mia"), Names.matching("Mia", listOf("Mia Rossi", "mia")) { listOf(it) })
        assertEquals(listOf("Mia Rossi", "Mia Lopez"), Names.matching("Mia", listOf("Mia Rossi", "Mia Lopez", "Eve")) { listOf(it) })
    }

    @Test
    fun withoutASceneUntilAnotherIsChosen() {
        Scenes.save(context, state.copy(active = 0, focus = 1))
        val mia = Partner(name = "Mia").also { Partners.save(context, it) }
        val zoe = Partner(name = "Zoe").also { Partners.save(context, it) }
        assertFalse(QuickSwitch.switchTo(context, "chat.a", zoe))
        assertEquals(zoe.id, QuickSwitch.current(context, "chat.a")?.id)
        QuickSwitch.onClose(context, "chat.a")
        assertEquals(zoe.id, QuickSwitch.current(context, "chat.a")?.id)
        // coming back to the app: who {her} was too
        assertEquals(1, QuickSwitch.focusIn(context, "chat.a", Scenes.load(context).copy(focus = 0)))
        // another name, or another scene
        Scenes.save(context, Scenes.load(context).copy(focus = 0))
        assertEquals(mia.id, QuickSwitch.current(context, "chat.a")?.id)
        Scenes.save(context, Scenes.load(context).copy(active = 1, focus = 0))
        assertNull(QuickSwitch.current(context, "chat.a"))
    }

    @Test
    fun withoutAnyScene() {
        val zoe = Partner(name = "Zoe").also { Partners.save(context, it) }
        assertFalse(QuickSwitch.switchTo(context, "chat.a", zoe))
        assertEquals(zoe.id, QuickSwitch.current(context, "chat.a")?.id)
        assertTrue(Scenes.load(context).scenes.isEmpty())
    }
}
