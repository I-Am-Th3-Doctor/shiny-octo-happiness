package io.github.iamth3doctor.searchlight.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwitchCommandTest {

    @Test fun namingASettingShowsItsSwitch() {
        assertEquals(SwitchCommand(QuickSwitch.WIFI, null), SwitchCommand.parse("wifi"))
        assertEquals(SwitchCommand(QuickSwitch.BLUETOOTH, null), SwitchCommand.parse("Bluetooth"))
        assertEquals(SwitchCommand(QuickSwitch.TORCH, null), SwitchCommand.parse(" torch "))
        assertEquals(SwitchCommand(QuickSwitch.WIFI, null), SwitchCommand.parse("Wi-Fi"))
        assertEquals(SwitchCommand(QuickSwitch.TORCH, null), SwitchCommand.parse("flashlight"))
    }

    @Test fun onAndOffAreCommands() {
        assertEquals(SwitchCommand(QuickSwitch.TORCH, true), SwitchCommand.parse("torch on"))
        assertEquals(SwitchCommand(QuickSwitch.WIFI, false), SwitchCommand.parse("wifi off"))
        assertEquals(SwitchCommand(QuickSwitch.BLUETOOTH, true), SwitchCommand.parse("BLUETOOTH  ON"))
        assertEquals(SwitchCommand(QuickSwitch.BLUETOOTH, false), SwitchCommand.parse("bluetooth off"))
        assertEquals(SwitchCommand(QuickSwitch.WIFI, true), SwitchCommand.parse("wi fi on"))
    }

    @Test fun otherTextIsNotACommand() {
        assertNull(SwitchCommand.parse(""))
        assertNull(SwitchCommand.parse("wif"))
        assertNull(SwitchCommand.parse("torches"))
        assertNull(SwitchCommand.parse("torch app"))
        assertNull(SwitchCommand.parse("on"))
        assertNull(SwitchCommand.parse("wifi o"))
        assertNull(SwitchCommand.parse("bluetooth headphones"))
    }
}
