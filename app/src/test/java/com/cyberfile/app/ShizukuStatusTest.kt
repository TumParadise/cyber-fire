package com.cyberfile.app

import com.cyberfile.app.shizuku.ShizukuStatus
import com.cyberfile.app.shizuku.resolveShizukuStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ShizukuStatusTest {

    private fun resolve(
        alive: Boolean = true,
        preV11: Boolean = false,
        granted: Boolean = false,
        denied: Boolean = false
    ) = resolveShizukuStatus({ alive }, { preV11 }, { granted }, { denied })

    @Test
    fun deadBinder_asksNothingElse() {
        val unexpected: () -> Boolean = { throw AssertionError("must not be called") }
        assertEquals(
            ShizukuStatus.NOT_RUNNING,
            resolveShizukuStatus({ false }, unexpected, unexpected, unexpected)
        )
    }

    @Test
    fun preV11_doesNotCheckPermission() {
        val unexpected: () -> Boolean = { throw AssertionError("must not be called") }
        assertEquals(
            ShizukuStatus.UNSUPPORTED_VERSION,
            resolveShizukuStatus({ true }, { true }, unexpected, unexpected)
        )
    }

    @Test
    fun permissionStates() {
        assertEquals(ShizukuStatus.READY, resolve(granted = true))
        assertEquals(ShizukuStatus.PERMISSION_REQUIRED, resolve())
        assertEquals(ShizukuStatus.PERMISSION_DENIED, resolve(denied = true))
    }
}
