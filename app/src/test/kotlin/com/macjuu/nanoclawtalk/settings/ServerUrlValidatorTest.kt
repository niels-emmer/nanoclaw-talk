package com.macjuu.nanoclawtalk.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerUrlValidatorTest {
    @Test
    fun `accepts https and strips surrounding whitespace and a trailing slash`() {
        assertEquals(
            ServerUrlValidator.Result.Valid("https://office-pc.tail8ccade.ts.net/nanoclaw"),
            ServerUrlValidator.validate("  https://office-pc.tail8ccade.ts.net/nanoclaw/  "),
        )
    }

    @Test
    fun `rejects plain http for a non-loopback host`() {
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.CLEARTEXT),
            ServerUrlValidator.validate("http://office-pc.tail8ccade.ts.net"),
        )
    }

    @Test
    fun `accepts plain http on loopback for local development`() {
        assertEquals(
            ServerUrlValidator.Result.Valid("http://127.0.0.1:8080"),
            ServerUrlValidator.validate("http://127.0.0.1:8080"),
        )
    }

    @Test
    fun `rejects plain http on IPv6 loopback because the OS cleartext policy does not list it`() {
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.CLEARTEXT),
            ServerUrlValidator.validate("http://[::1]:8080"),
        )
    }

    @Test
    fun `rejects an empty value`() {
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.EMPTY),
            ServerUrlValidator.validate("   "),
        )
    }

    @Test
    fun `rejects a value without a scheme or host`() {
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.MALFORMED),
            ServerUrlValidator.validate("office-pc.tail8ccade.ts.net"),
        )
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.MALFORMED),
            ServerUrlValidator.validate("ftp://office-pc.tail8ccade.ts.net"),
        )
    }

    @Test
    fun `rejects userinfo, query and fragment so a pasted credential is never stored`() {
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.MALFORMED),
            ServerUrlValidator.validate("https://user:pass@host.example.ts.net"),
        )
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.MALFORMED),
            ServerUrlValidator.validate("https://host.example.ts.net/?token=abc"),
        )
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.MALFORMED),
            ServerUrlValidator.validate("https://host.example.ts.net/#frag"),
        )
    }

    @Test
    fun `normalises an uppercase scheme and host and rejects a bad port`() {
        assertEquals(
            ServerUrlValidator.Result.Valid("https://host.example.ts.net/base"),
            ServerUrlValidator.validate("HTTPS://Host.Example.TS.NET/base"),
        )
        assertEquals(
            ServerUrlValidator.Result.Invalid(ServerUrlValidator.Reason.MALFORMED),
            ServerUrlValidator.validate("https://host.example.ts.net:99999"),
        )
    }
}
