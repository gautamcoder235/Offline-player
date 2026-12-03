package com.coda.player.core.online

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SsrfGuardTest {

    @Test
    fun allowsPublicHttpsAndHttpUrls() {
        assertThat(SsrfGuard.isSafeRemoteUrl("https://itunes.apple.com/search?term=test")).isTrue()
        assertThat(SsrfGuard.isSafeRemoteUrl("https://rr1---sn-4g5e6nsz.googlevideo.com/videoplayback?expire=9999999999")).isTrue()
        assertThat(SsrfGuard.isSafeRemoteUrl("http://8.8.8.8/audio.m4a")).isTrue()
    }

    @Test
    fun blocksLoopbackPrivateLinkLocalMetadataAndNonHttpSchemes() {
        val blocked = listOf(
            "",
            "   ",
            "file:///etc/passwd",
            "ftp://example.com/song.mp3",
            "javascript:alert(1)",
            "http://localhost/proxy",
            "http://api.localhost:8080/test",
            "http://printer.local/stream",
            "http://metadata.google.internal/computeMetadata/v1/",
            "http://127.0.0.1:8080/audio",
            "http://[::1]/audio",
            "http://[::ffff:127.0.0.1]/audio",
            "http://10.0.0.1/internal",
            "http://172.16.5.4/internal",
            "http://192.168.1.10/router",
            "http://169.254.169.254/latest/meta-data/",
            "http://0.0.0.0/bind",
            "http://100.64.0.1/cgnat",
            "http://[fc00::1]/ula",
            "http://[fe80::1]/link-local",
            "http://255.255.255.255/broadcast",
        )

        for (url in blocked) {
            assertThat(SsrfGuard.isSafeRemoteUrl(url)).isFalse()
        }
    }
}
