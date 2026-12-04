package com.jossephus.chuchu.data.backup

import com.jossephus.chuchu.model.AuthMethod
import com.jossephus.chuchu.model.HostProfile
import com.jossephus.chuchu.model.MultiplexerType
import com.jossephus.chuchu.model.SshKey
import com.jossephus.chuchu.model.Transport
import com.jossephus.chuchu.service.backup.ChuchuBackupCodec
import com.jossephus.chuchu.service.backup.NativeBackupBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ChuchuBackupCoreTest {
    private companion object {
        const val ENCODED_NULL_LONG_SIZE = 1
    }

    @Test
    fun encryptedBackupRoundTripPreservesAllCurrentFields() {
        assumeNativeBackupAvailable()
        val payload = samplePayload()

        val encrypted = ChuchuBackupCodec.encrypt(payload, "correct horse".toCharArray())
        val decrypted = ChuchuBackupCodec.decrypt(encrypted, "correct horse".toCharArray())

        assertEquals(payload, decrypted)
        assertEquals("echo hello", decrypted.hosts.single().postConnectCommand)
        assertEquals(MultiplexerType.Tmux, decrypted.hosts.single().multiplexer)
        assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("PRIVATE KEY"))
    }

    @Test(expected = InvalidBackupPassphraseException::class)
    fun wrongPassphraseFailsWithoutPayload() {
        assumeNativeBackupAvailable()
        val encrypted = ChuchuBackupCodec.encrypt(samplePayload(), "right".toCharArray())

        ChuchuBackupCodec.decrypt(encrypted, "wrong".toCharArray())
    }

    @Test
    fun encryptedBackupsUseFreshSaltAndIv() {
        assumeNativeBackupAvailable()
        val payload = samplePayload()

        val first = ChuchuBackupCodec.encrypt(payload, "same passphrase".toCharArray())
        val second = ChuchuBackupCodec.encrypt(payload, "same passphrase".toCharArray())

        assertFalse(first.contentEquals(second))
    }

    @Test(expected = InvalidBackupPassphraseException::class)
    fun encryptedBackupRejectsCiphertextTampering() {
        assumeNativeBackupAvailable()
        val encrypted = ChuchuBackupCodec.encrypt(samplePayload(), "right".toCharArray())
        encrypted[encrypted.lastIndex] = (encrypted[encrypted.lastIndex].toInt() xor 0x01).toByte()

        ChuchuBackupCodec.decrypt(encrypted, "right".toCharArray())
    }

    @Test(expected = BackupFormatException::class)
    fun encryptedBackupRejectsOversizedCiphertextBeforeAllocation() {
        assumeNativeBackupAvailable()
        val encrypted = ChuchuBackupCodec.encrypt(samplePayload(), "right".toCharArray())
        writeIntAt(
            encrypted,
            offset = ciphertextSizeOffset(encrypted),
            value = ChuchuBackupCodec.MAX_BACKUP_SIZE_BYTES + 1,
        )

        ChuchuBackupCodec.decrypt(encrypted, "right".toCharArray())
    }

    @Test(expected = BackupFormatException::class)
    fun payloadEncodeRejectsOversizedStrings() {
        val oversizedName = "x".repeat((4 * 1024 * 1024) + 1)

        ChuchuBackupCodec.encodePayload(
            samplePayload().copy(
                keys = listOf(BackupSshKey.fromEntity(sampleKey(name = oversizedName))),
            ),
        )
    }

    @Test
    fun importPlanReusesIdenticalKeysAndRenamesConflictingKeys() {
        val existing = sampleKey(id = 50L, name = "main")
        val conflicting = sampleKey(id = 1L, name = "main", privateKeyPem = "DIFFERENT")
        val identical = BackupSshKey.fromEntity(existing.copy(id = 2L))
        val payload = BackupPayload(
            keys = listOf(identical, BackupSshKey.fromEntity(conflicting)),
            hosts = emptyList(),
        )

        val plan = ChuchuBackupImportPlanner.planImport(
            payload = payload,
            existingKeys = listOf(existing),
            existingHosts = emptyList(),
        )

        assertEquals(1, plan.keyReuseCount)
        assertEquals(1, plan.keyInsertCount)
        val insert = plan.keyActions.filterIsInstance<KeyImportAction.Insert>().single()
        assertEquals("main-2", insert.key.name)
        assertEquals(0L, insert.key.id)
        assertTrue(insert.renamed)
    }

    @Test
    fun importPlanNeverPreservesExportedPrimaryKeys() {
        val payload = BackupPayload(
            keys = listOf(BackupSshKey.fromEntity(sampleKey(id = 10L, name = "new"))),
            hosts = listOf(BackupHostProfile.fromEntity(sampleHost(id = 10L, keyId = 10L))),
        )

        val plan = ChuchuBackupImportPlanner.planImport(
            payload = payload,
            existingKeys = listOf(sampleKey(id = 10L, name = "local")),
            existingHosts = listOf(sampleHost(id = 10L, name = "local-host", keyId = null)),
        )

        val insertKey = plan.keyActions.filterIsInstance<KeyImportAction.Insert>().single()
        val insertHost = plan.hostActions.single()
        assertEquals(0L, insertKey.key.id)
        assertEquals(0L, insertHost.host.id)
        assertEquals("new", insertKey.key.name)
        assertEquals("server", insertHost.host.name)
    }

    @Test
    fun importPlanRemapsHostsToReusedLocalKeyIds() {
        val existing = sampleKey(id = 77L, name = "main")
        val payload = BackupPayload(
            keys = listOf(BackupSshKey.fromEntity(existing.copy(id = 1L))),
            hosts = listOf(BackupHostProfile.fromEntity(sampleHost(id = 2L, keyId = 1L))),
        )

        val plan = ChuchuBackupImportPlanner.planImport(
            payload = payload,
            existingKeys = listOf(existing),
            existingHosts = emptyList(),
        )

        assertEquals(77L, plan.hostActions.single().host.keyId)
        assertNull(plan.hostActions.single().keyActionIndex)
    }

    @Test
    fun importPlanTracksInsertedKeyForDeferredHostRemap() {
        val payload = BackupPayload(
            keys = listOf(BackupSshKey.fromEntity(sampleKey(id = 1L, name = "main"))),
            hosts = listOf(BackupHostProfile.fromEntity(sampleHost(id = 2L, keyId = 1L))),
        )

        val plan = ChuchuBackupImportPlanner.planImport(
            payload = payload,
            existingKeys = emptyList(),
            existingHosts = emptyList(),
        )

        assertNull(plan.hostActions.single().host.keyId)
        assertEquals(0, plan.hostActions.single().keyActionIndex)
    }

    @Test(expected = BackupFormatException::class)
    fun importPlanRejectsMissingKeyReferences() {
        val payload = BackupPayload(
            keys = emptyList(),
            hosts = listOf(BackupHostProfile.fromEntity(sampleHost(id = 2L, keyId = 1L))),
        )

        ChuchuBackupImportPlanner.planImport(
            payload = payload,
            existingKeys = emptyList(),
            existingHosts = emptyList(),
        )
    }

    @Test
    fun payloadV4PreservesPluginTransportId() {
        val host = sampleHost(transport = Transport.Plugin).copy(transportId = "rex")
        val payload = samplePayload().copy(hosts = listOf(BackupHostProfile.fromEntity(host)))

        val decoded = ChuchuBackupCodec.decodePayload(ChuchuBackupCodec.encodePayload(payload))

        assertEquals(Transport.Plugin, decoded.hosts.single().transport)
        assertEquals("rex", decoded.hosts.single().transportId)
    }

    @Test
    fun payloadV3DefaultsTransportIdToNull() {
        val host = sampleHost(id = 3L, transport = Transport.SSH).copy(jumpHostId = 2L)
        val latest = ChuchuBackupCodec.encodePayload(
            samplePayload().copy(hosts = listOf(BackupHostProfile.fromEntity(host))),
        )
        writeIntAt(latest, offset = Int.SIZE_BYTES, value = 3)
        val v3 = latest.copyOf(latest.size - BOOLEAN_FIELD_SIZE - NULL_FIELD_SIZE)

        val decoded = ChuchuBackupCodec.decodePayload(v3)

        assertNull(decoded.hosts.single().transportId)
        assertEquals(2L, decoded.hosts.single().jumpHostId)
    }

    @Test
    fun payloadV5PreservesViaTailnet() {
        val host = sampleHost(id = 3L, transport = Transport.SSH).copy(viaTailnet = true)
        val payload = samplePayload().copy(hosts = listOf(BackupHostProfile.fromEntity(host)))

        val decoded = ChuchuBackupCodec.decodePayload(ChuchuBackupCodec.encodePayload(payload))

        assertEquals(payload, decoded)
        assertTrue(decoded.hosts.single().viaTailnet)
    }

    @Test
    fun payloadV4DefaultsViaTailnetToFalse() {
        val host = sampleHost(id = 3L, transport = Transport.SSH).copy(viaTailnet = true)
        val latest = ChuchuBackupCodec.encodePayload(
            samplePayload().copy(hosts = listOf(BackupHostProfile.fromEntity(host))),
        )
        writeIntAt(latest, offset = Int.SIZE_BYTES, value = 4)
        val v4 = latest.copyOf(latest.size - BOOLEAN_FIELD_SIZE)

        val decoded = ChuchuBackupCodec.decodePayload(v4)

        assertFalse(decoded.hosts.single().viaTailnet)
    }

    @Test(expected = BackupFormatException::class)
    fun payloadDecodeRejectsUnknownEnums() {
        val payload = samplePayload().copy(
            hosts = listOf(BackupHostProfile.fromEntity(sampleHost(authMethod = AuthMethod.Key))),
        )
        val encoded = ChuchuBackupCodec.encodePayload(payload)
        replaceLastAscii(encoded, "Key", "Bog")

        ChuchuBackupCodec.decodePayload(encoded)
    }

    @Test
    fun payloadV2PreservesMultiplexerWithStableLowercaseId() {
        val encoded = ChuchuBackupCodec.encodePayload(samplePayload())
        val encodedText = String(encoded, Charsets.ISO_8859_1)
        val decoded = ChuchuBackupCodec.decodePayload(encoded)

        assertTrue(encodedText.contains("tmux"))
        assertFalse(encodedText.contains("Tmux"))
        assertEquals(MultiplexerType.Tmux, decoded.hosts.single().multiplexer)
    }

    @Test
    fun payloadV2ReadsLegacyEnumMultiplexerName() {
        val encoded = ChuchuBackupCodec.encodePayload(samplePayload())
        replaceLastAscii(encoded, "tmux", "Tmux")

        val decoded = ChuchuBackupCodec.decodePayload(encoded)

        assertEquals(MultiplexerType.Tmux, decoded.hosts.single().multiplexer)
    }

    @Test
    fun payloadV1DefaultsMultiplexerToNull() {
        val latest = ChuchuBackupCodec.encodePayload(samplePayload())
        writeIntAt(latest, offset = Int.SIZE_BYTES, value = 1)
        val v1 = latest.copyOf(
            latest.size - BOOLEAN_FIELD_SIZE - ENCODED_NULL_LONG_SIZE -
                encodedNullableStringSize(MultiplexerType.Tmux.id) - NULL_FIELD_SIZE,
        )

        val decoded = ChuchuBackupCodec.decodePayload(v1)

        assertNull(decoded.hosts.single().multiplexer)
        assertEquals("echo hello", decoded.hosts.single().postConnectCommand)
    }

    @Test
    fun payloadV3PreservesJumpHostId() {
        val payload = jumpPayload()

        val decoded = ChuchuBackupCodec.decodePayload(ChuchuBackupCodec.encodePayload(payload))

        assertEquals(payload, decoded)
        assertEquals(2L, decoded.hosts.single { it.id == 3L }.jumpHostId)
    }

    @Test
    fun payloadV2DefaultsJumpHostToNull() {
        val latest = ChuchuBackupCodec.encodePayload(samplePayload())
        writeIntAt(latest, offset = Int.SIZE_BYTES, value = 2)
        val v2 = latest.copyOf(latest.size - BOOLEAN_FIELD_SIZE - ENCODED_NULL_LONG_SIZE - NULL_FIELD_SIZE)

        val decoded = ChuchuBackupCodec.decodePayload(v2)

        assertNull(decoded.hosts.single().jumpHostId)
        assertEquals(MultiplexerType.Tmux, decoded.hosts.single().multiplexer)
    }

    @Test
    fun importPlanCarriesExportedJumpHostReference() {
        val plan = ChuchuBackupImportPlanner.planImport(
            payload = jumpPayload(),
            existingKeys = emptyList(),
            existingHosts = emptyList(),
        )

        val target = plan.hostActions.single { it.exportedId == 3L }
        assertEquals(2L, target.exportedJumpHostId)
        assertNull(plan.hostActions.single { it.exportedId == 2L }.exportedJumpHostId)
    }

    @Test(expected = BackupFormatException::class)
    fun importPlanRejectsMissingJumpHostReferences() {
        val payload = BackupPayload(
            keys = emptyList(),
            hosts = listOf(
                BackupHostProfile.fromEntity(
                    sampleHost(id = 3L, keyId = null, authMethod = AuthMethod.Password)
                        .copy(jumpHostId = 99L),
                ),
            ),
        )

        ChuchuBackupImportPlanner.planImport(payload, emptyList(), emptyList())
    }

    @Test(expected = BackupFormatException::class)
    fun importPlanRejectsSelfJumpHost() {
        val payload = BackupPayload(
            keys = emptyList(),
            hosts = listOf(
                BackupHostProfile.fromEntity(
                    sampleHost(id = 3L, keyId = null, authMethod = AuthMethod.Password)
                        .copy(jumpHostId = 3L),
                ),
            ),
        )

        ChuchuBackupImportPlanner.planImport(payload, emptyList(), emptyList())
    }

    @Test(expected = BackupFormatException::class)
    fun payloadDecodeRejectsMalformedBytes() {
        ChuchuBackupCodec.decodePayload(byteArrayOf(1, 2, 3))
    }

    private fun assumeNativeBackupAvailable() {
        assumeTrue("native backup bridge unavailable in this JVM", NativeBackupBridge().isLoaded())
    }

    private fun jumpPayload(): BackupPayload = BackupPayload(
        keys = listOf(BackupSshKey.fromEntity(sampleKey())),
        hosts = listOf(
            BackupHostProfile.fromEntity(sampleHost(id = 2L, name = "bastion", transport = Transport.SSH)),
            BackupHostProfile.fromEntity(
                sampleHost(id = 3L, name = "internal", transport = Transport.SSH).copy(jumpHostId = 2L),
            ),
        ),
    )

    private fun samplePayload(): BackupPayload = BackupPayload(
        keys = listOf(BackupSshKey.fromEntity(sampleKey())),
        hosts = listOf(BackupHostProfile.fromEntity(sampleHost())),
    )

    private fun sampleKey(
        id: Long = 1L,
        name: String = "main",
        privateKeyPem: String = "-----BEGIN PRIVATE KEY-----\nabc\n-----END PRIVATE KEY-----",
    ): SshKey = SshKey(
        id = id,
        name = name,
        algorithm = "ED25519",
        privateKeyPem = privateKeyPem,
        publicKeyOpenSsh = "ssh-ed25519 AAAA test",
        createdAtEpochMs = 1234L,
    )

    private fun sampleHost(
        id: Long = 2L,
        name: String = "server",
        keyId: Long? = 1L,
        authMethod: AuthMethod = AuthMethod.KeyWithPassphrase,
        transport: Transport = Transport.Mosh,
    ): HostProfile = HostProfile(
        id = id,
        name = name,
        host = "example.com",
        port = 2222,
        username = "salem",
        password = "saved-password",
        keyId = keyId,
        keyPassphrase = "key-passphrase",
        transport = transport,
        authMethod = authMethod,
        requireAuthOnConnect = true,
        postConnectCommand = "echo hello",
        multiplexer = MultiplexerType.Tmux,
    )

    private val NULL_FIELD_SIZE = 1
    private val BOOLEAN_FIELD_SIZE = 1

    private fun encodedNullableStringSize(value: String): Int =
        1 + Int.SIZE_BYTES + value.toByteArray(Charsets.UTF_8).size

    private fun ciphertextSizeOffset(bytes: ByteArray): Int {
        var offset = Int.SIZE_BYTES * 5
        val saltSize = readIntAt(bytes, offset)
        offset += Int.SIZE_BYTES + saltSize
        val ivSize = readIntAt(bytes, offset)
        offset += Int.SIZE_BYTES + ivSize
        return offset
    }

    private fun readIntAt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xff) shl 24) or
            ((bytes[offset + 1].toInt() and 0xff) shl 16) or
            ((bytes[offset + 2].toInt() and 0xff) shl 8) or
            (bytes[offset + 3].toInt() and 0xff)
    }

    private fun writeIntAt(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }

    private fun replaceLastAscii(bytes: ByteArray, oldValue: String, newValue: String) {
        val oldBytes = oldValue.toByteArray(Charsets.UTF_8)
        val newBytes = newValue.toByteArray(Charsets.UTF_8)
        require(oldBytes.size == newBytes.size)
        var matchIndex = -1
        for (index in 0..bytes.size - oldBytes.size) {
            if (oldBytes.indices.all { offset -> bytes[index + offset] == oldBytes[offset] }) {
                matchIndex = index
            }
        }
        require(matchIndex >= 0)
        newBytes.copyInto(bytes, destinationOffset = matchIndex)
    }
}
