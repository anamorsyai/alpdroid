package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The guest command used to be prefixed with a shell EXIT trap meant to kill whatever a tool left in
 * the shell's process group. It never ran: the dollars were backslash-escaped, so the shell handed
 * `kill` the literal two characters "$$" instead of a pid, and every invocation failed with "illegal
 * pid". A version that did run would be worse — proot and the shell share one process group
 * (pty_bridge.c setsid()s the guest leader), so killing that group SIGKILLs proot itself, the process
 * whose exit status this app reports, turning every clean exit into 137.
 *
 * The group is reaped where it can be, in pty_bridge.c (on child exit and on tab close) and by
 * PtySession.destroy()'s /proc scan. These tests pin the guest command as the plain shell and guard
 * against the trap coming back.
 */
class AlpineSessionExitTrapTest {
    @Test
    fun theInteractiveGuestCommandIsJustTheShell() {
        assertEquals("/bin/sh -i", AlpineSession.INTERACTIVE_COMMAND)
    }

    @Test
    fun noShellTrapIsPrependedToTheGuestCommand() {
        val command = AlpineSession.INTERACTIVE_COMMAND
        assertFalse("a shell EXIT trap here never worked, and would kill proot", command.contains("trap"))
        assertFalse("no process-group kill belongs in the guest command", command.contains("kill"))
    }
}
