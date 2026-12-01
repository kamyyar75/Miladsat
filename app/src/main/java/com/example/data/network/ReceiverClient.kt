package com.example.data.network

import com.example.data.model.ChannelItem
import com.example.data.model.CurrentChannelInfo
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.RemoteKey
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import java.util.concurrent.ConcurrentHashMap

interface ReceiverClient {
    suspend fun connectAndProbe(profile: ReceiverProfile): Result<String>
    suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>>
    suspend fun fetchCurrentChannel(profile: ReceiverProfile): Result<CurrentChannelInfo?> = Result.success(null)
    suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry>
    suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit>
    suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String>
    suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit>
    suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String>
    suspend fun resolveStreamCandidates(profile: ReceiverProfile, channel: ChannelItem?): List<String> =
        listOfNotNull(resolveStreamUrl(profile, channel).getOrNull()).distinct()
    suspend fun disconnect() {}
}

class ReceiverClientRouter(
    private val gmScreenClient: GmScreenProtocolClient,
    private val enigma2Client: Enigma2ProtocolClient,
    private val directStreamClient: DirectStreamClient
) : ReceiverClient {

    private val detectedProtocolByKey = ConcurrentHashMap<String, ReceiverProtocol>()
    private val resolvedProfileByKey = ConcurrentHashMap<String, ReceiverProfile>()

    private fun keyFor(profile: ReceiverProfile): String = "${profile.ipAddress}:${profile.controlPort}"

    private fun resolvedProfile(profile: ReceiverProfile): Pair<ReceiverProfile, ReceiverClient> {
        val activeProfile = resolvedProfileByKey[keyFor(profile)] ?: profile
        val activeProto = if (activeProfile.protocol == ReceiverProtocol.AUTO_DETECT) {
            detectedProtocolByKey[keyFor(profile)] ?: ReceiverProtocol.GMSCREEN_TCP
        } else {
            activeProfile.protocol
        }
        val client = when (activeProto) {
            ReceiverProtocol.GMSCREEN_TCP, ReceiverProtocol.AUTO_DETECT -> gmScreenClient
            ReceiverProtocol.ENIGMA2_OPENWEBIF -> enigma2Client
            ReceiverProtocol.DIRECT_STREAM -> directStreamClient
        }
        return activeProfile.copy(protocol = activeProto) to client
    }

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> {
        if (profile.protocol != ReceiverProtocol.AUTO_DETECT) {
            val client = resolvedProfile(profile).second
            val res = client.connectAndProbe(profile)
            if (res.isSuccess) {
                resolvedProfileByKey[keyFor(profile)] = profile
                detectedProtocolByKey[keyFor(profile)] = profile.protocol
            }
            return res
        }

        // 1. Try G-MScreen on requested port (default 20000) and alt ports 8000, 2871, 19620
        val gmPorts = listOf(profile.controlPort, 20000, 8000, 2871, 19620).distinct()
        for (port in gmPorts) {
            val candidate = profile.copy(controlPort = port, streamPort = 8085, protocol = ReceiverProtocol.GMSCREEN_TCP)
            val res = gmScreenClient.connectAndProbe(candidate)
            if (res.isSuccess) {
                detectedProtocolByKey[keyFor(profile)] = ReceiverProtocol.GMSCREEN_TCP
                resolvedProfileByKey[keyFor(profile)] = candidate
                return res
            }
        }

        // 2. Try Enigma2 / OpenWebif on port 80 and 8080
        val webPorts = listOf(profile.controlPort, 80, 8080).distinct()
        for (port in webPorts) {
            val candidate = profile.copy(controlPort = port, streamPort = 8001, protocol = ReceiverProtocol.ENIGMA2_OPENWEBIF)
            val res = enigma2Client.connectAndProbe(candidate)
            if (res.isSuccess) {
                detectedProtocolByKey[keyFor(profile)] = ReceiverProtocol.ENIGMA2_OPENWEBIF
                resolvedProfileByKey[keyFor(profile)] = candidate
                return res
            }
        }

        // 3. Fallback to Direct Stream if URL override is provided
        if (profile.streamUrlOverride.isNotBlank()) {
            val res = directStreamClient.connectAndProbe(profile)
            if (res.isSuccess) {
                detectedProtocolByKey[keyFor(profile)] = ReceiverProtocol.DIRECT_STREAM
                resolvedProfileByKey[keyFor(profile)] = profile
                return res
            }
        }

        return gmScreenClient.connectAndProbe(profile.copy(protocol = ReceiverProtocol.GMSCREEN_TCP))
    }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> {
        val (resolved, client) = resolvedProfile(profile)
        val primary = client.fetchChannels(resolved)
        if (primary.isSuccess && primary.getOrNull().orEmpty().isNotEmpty()) {
            return primary
        }
        if (client !== enigma2Client) {
            for (httpPort in listOf(80, 8080, 8085)) {
                val e2 = enigma2Client.fetchChannels(profile.copy(controlPort = httpPort, streamPort = 8001))
                if (e2.isSuccess && e2.getOrNull().orEmpty().isNotEmpty()) {
                    return e2
                }
            }
        }
        return primary
    }

    override suspend fun fetchCurrentChannel(profile: ReceiverProfile): Result<CurrentChannelInfo?> {
        val (resolved, client) = resolvedProfile(profile)
        val primary = client.fetchCurrentChannel(resolved)
        if (primary.isSuccess && primary.getOrNull() != null) {
            return primary
        }
        if (client !== enigma2Client) {
            val e2 = enigma2Client.fetchCurrentChannel(profile.copy(controlPort = 80, streamPort = 8001))
            if (e2.isSuccess && e2.getOrNull() != null) return e2
        }
        return primary
    }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> {
        val (resolved, client) = resolvedProfile(profile)
        val primary = client.fetchSignal(resolved)
        if (primary.isSuccess) return primary
        if (client !== enigma2Client) {
            val e2 = enigma2Client.fetchSignal(profile.copy(controlPort = 80, streamPort = 8001))
            if (e2.isSuccess) return e2
        }
        return primary
    }

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit> {
        val (resolved, client) = resolvedProfile(profile)
        return client.sendRemoteKey(resolved, key)
    }

    override suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String> {
        val (resolved, client) = resolvedProfile(profile)
        return client.zapChannel(resolved, channel)
    }

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit> {
        val (resolved, client) = resolvedProfile(profile)
        return client.tuneTransponder(resolved, tp)
    }

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String> {
        val (resolved, client) = resolvedProfile(profile)
        return client.resolveStreamUrl(resolved, channel)
    }

    override suspend fun resolveStreamCandidates(profile: ReceiverProfile, channel: ChannelItem?): List<String> {
        val (resolved, client) = resolvedProfile(profile)
        return client.resolveStreamCandidates(resolved, channel)
    }

    override suspend fun disconnect() {
        gmScreenClient.disconnect()
    }
}
