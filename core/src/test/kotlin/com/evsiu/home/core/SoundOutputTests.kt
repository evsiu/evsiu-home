package com.evsiu.home.core

import com.evsiu.home.core.home.SoundOutput
import kotlin.test.Test
import kotlin.test.assertEquals

class SoundOutputTest {
    private val list = """"outputData":[{"name":"HDMI","tag":"HDMI","enable":true},{"name":"OPT\/COAX","tag":"SPDIF","enable":true},{"name":"L\/R analog audio","tag":"AV","enable":true},{"name":"USB audio output","tag":"USB","enable":false}]"""

    @Test
    fun readsTheSelectedPlug() {
        val at = { i: Int -> SoundOutput.selected("""{"status":200,"inputIndex":0,$list,"outputIndex":$i}""") }
        assertEquals("HDMI", at(0))
        assertEquals("SPDIF", at(1))
        assertEquals(listOf(false, true, true, false), listOf(0, 1, 2, 3).map { SoundOutput.silentOverHdmi(at(it)) })
    }

    @Test
    fun saysNothingWhenTheBoxDoesNot() {
        for (b in listOf(null, "", "not json", "[]", """{"status":805}""", """{"outputIndex":9,$list}""", """{"outputIndex":-1,$list}""")) {
            assertEquals(null, SoundOutput.selected(b))
            assertEquals(false, SoundOutput.silentOverHdmi(SoundOutput.selected(b)))
        }
    }
}
