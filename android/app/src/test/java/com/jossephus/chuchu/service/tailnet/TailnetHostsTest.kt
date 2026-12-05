package com.jossephus.chuchu.service.tailnet

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TailnetHostsTest {
    @Test
    fun matchesTailnetAddresses() {
        assertTrue(looksLikeTailnetHost("100.71.44.101"))
        assertTrue(looksLikeTailnetHost("100.127.0.1:22"))
        assertTrue(looksLikeTailnetHost("box.taildbf71e.ts.net"))
        assertTrue(looksLikeTailnetHost("https://jossephus-rex.taildbf71e.ts.net/"))
        assertTrue(looksLikeTailnetHost("user@Box.Tail123.TS.NET."))
    }

    @Test
    fun ignoresOtherAddresses() {
        assertFalse(looksLikeTailnetHost(""))
        assertFalse(looksLikeTailnetHost("192.168.1.10"))
        assertFalse(looksLikeTailnetHost("100.63.255.255"))
        assertFalse(looksLikeTailnetHost("100.128.0.1"))
        assertFalse(looksLikeTailnetHost("100.64.0.256"))
        assertFalse(looksLikeTailnetHost("my-box"))
        assertFalse(looksLikeTailnetHost("example.com"))
        assertFalse(looksLikeTailnetHost("nots.net"))
    }
}
