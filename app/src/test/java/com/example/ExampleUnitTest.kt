package com.example

import com.example.remote.RemoteControlAuth
import com.example.remote.RemoteControlController
import com.example.remote.RemoteServerStatus
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

/**
 * Local JVM unit tests for Offline Orb geometry, palettes, and LAN Remote auth.
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun fluidGeometry_isBoundedAndContinuous() {
    for (i in 0..16) {
      val theta = (Math.PI * i / 16.0).toFloat()
      val st = kotlin.math.sin(theta)
      val ct = kotlin.math.cos(theta)
      for (j in 0..16) {
        val phi = (2.0 * Math.PI * j / 16.0).toFloat()
        val x = st * kotlin.math.cos(phi)
        val y = ct
        val z = st * kotlin.math.sin(phi)
        val disp = com.example.ui.orb.fluid(x, y, z, i * 0.65f)
        assertTrue("Displacement must be finite", disp.isFinite())
        assertTrue("Displacement must remain bounded", kotlin.math.abs(disp) <= 0.60f)
      }
    }
  }

  @Test
  fun fluidPalettes_areComplete() {
    assertTrue(com.example.ui.orb.CoolPalette.size >= 5)
    assertTrue(com.example.ui.orb.WarmPalette.size >= 5)
  }

  @Test
  fun remoteControlAuth_acceptsValidSignedRequestAndRejectsReplay() {
    val auth = RemoteControlAuth(maxSkewSeconds = 60L, maxCachedNonces = 16)
    val secret = "0123456789abcdef0123456789abcdef"
    val now = 1_750_000_000L
    val nonce = "abc12345_nonce_1"
    val body = """{"durationSeconds":900}"""
    val canonical = "POST\n/api/toggle\n$now\n$nonce\n$body"
    val sig = RemoteControlAuth.computeHmacSha256Hex(secret, canonical)

    val first = auth.verifyRequest(
      secretHex = secret,
      method = "POST",
      path = "/api/toggle",
      timestampHeader = now.toString(),
      nonceHeader = nonce,
      signatureHeader = sig,
      body = body,
      nowEpochSec = now + 2L
    )
    assertEquals(RemoteControlAuth.AuthResult.Authorized, first)

    // Replaying exact same nonce must be rejected
    val replay = auth.verifyRequest(
      secretHex = secret,
      method = "POST",
      path = "/api/toggle",
      timestampHeader = now.toString(),
      nonceHeader = nonce,
      signatureHeader = sig,
      body = body,
      nowEpochSec = now + 3L
    )
    assertTrue(replay is RemoteControlAuth.AuthResult.Rejected)
  }

  @Test
  fun remoteControlAuth_rejectsTamperedBodyExpiredTimestampAndWrongKey() {
    val auth = RemoteControlAuth(maxSkewSeconds = 60L)
    val secret = "0123456789abcdef0123456789abcdef"
    val now = 1_750_000_000L
    val nonce = "nonce_valid_999"
    val canonical = "POST\n/api/enable\n$now\n$nonce\n{}"
    val sig = RemoteControlAuth.computeHmacSha256Hex(secret, canonical)

    // Wrong body
    val tampered = auth.verifyRequest(
      secretHex = secret,
      method = "POST",
      path = "/api/enable",
      timestampHeader = now.toString(),
      nonceHeader = nonce,
      signatureHeader = sig,
      body = """{"durationSeconds":5}""",
      nowEpochSec = now
    )
    assertTrue(tampered is RemoteControlAuth.AuthResult.Rejected)

    // Expired timestamp
    val expired = auth.verifyRequest(
      secretHex = secret,
      method = "POST",
      path = "/api/enable",
      timestampHeader = (now - 120L).toString(),
      nonceHeader = nonce,
      signatureHeader = sig,
      body = "{}",
      nowEpochSec = now
    )
    assertTrue(expired is RemoteControlAuth.AuthResult.Rejected)

    // Wrong secret
    val wrongKey = auth.verifyRequest(
      secretHex = "fedcba9876543210fedcba9876543210",
      method = "POST",
      path = "/api/enable",
      timestampHeader = now.toString(),
      nonceHeader = nonce,
      signatureHeader = sig,
      body = "{}",
      nowEpochSec = now
    )
    assertTrue(wrongKey is RemoteControlAuth.AuthResult.Rejected)
  }

  @Test
  fun remoteControlAuth_validatesLanSubnetsOnly() {
    assertTrue(RemoteControlAuth.isPrivateOrLoopbackLanAddress(InetAddress.getByName("192.168.1.42")))
    assertTrue(RemoteControlAuth.isPrivateOrLoopbackLanAddress(InetAddress.getByName("10.0.0.12")))
    assertTrue(RemoteControlAuth.isPrivateOrLoopbackLanAddress(InetAddress.getByName("172.20.10.4")))
    assertTrue(RemoteControlAuth.isPrivateOrLoopbackLanAddress(InetAddress.getByName("127.0.0.1")))
    assertFalse(RemoteControlAuth.isPrivateOrLoopbackLanAddress(InetAddress.getByName("8.8.8.8")))
    assertFalse(RemoteControlAuth.isPrivateOrLoopbackLanAddress(InetAddress.getByName("1.1.1.1")))
  }

  @Test
  fun remoteControlController_updatesStatusTransitions() {
    RemoteControlController.setStatus(
      RemoteServerStatus.Running(port = 8765, ipAddress = "192.168.1.15", serviceName = "OfflineOrbPhone")
    )
    val running = RemoteControlController.status.value as? RemoteServerStatus.Running
    assertNotNull(running)
    assertEquals(8765, running?.port)
    RemoteControlController.setStatus(RemoteServerStatus.Stopped)
    assertEquals(RemoteServerStatus.Stopped, RemoteControlController.status.value)
  }
}
