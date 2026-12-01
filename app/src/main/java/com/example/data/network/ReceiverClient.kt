package com.example.data.network

import com.example.data.model.ChannelItem
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.RemoteKey
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem

interface ReceiverClient {
    suspend fun connectAndProbe(profile: ReceiverProfile): Result<String>
    suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>>
    suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry>
    suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit>
    suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String>
    suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit>
    suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String>
}

class ReceiverClientRouter(
    private val gmScreenClient: GmScreenProtocolClient,
    private val enigma2Client: Enigma2ProtocolClient,
    private val directStreamClient: DirectStreamClient
) : ReceiverClient {

    private fun delegate(profile: ReceiverProfile): ReceiverClient = when (profile.protocol) {
        ReceiverProtocol.GMSCREEN_TCP -> gmScreenClient
        ReceiverProtocol.ENIGMA2_OPENWEBIF -> enigma2Client
        ReceiverProtocol.DIRECT_STREAM -> directStreamClient
    }

    override suspend fun connectAndProbe(profile: ReceiverProfile) =
        delegate(profile).connectAndProbe(profile)

    override suspend fun fetchChannels(profile: ReceiverProfile) =
        delegate(profile).fetchChannels(profile)

    override suspend fun fetchSignal(profile: ReceiverProfile) =
        delegate(profile).fetchSignal(profile)

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey) =
        delegate(profile).sendRemoteKey(profile, key)

    override suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem) =
        delegate(profile).zapChannel(profile, channel)

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem) =
        delegate(profile).tuneTransponder(profile, tp)

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?) =
        delegate(profile).resolveStreamUrl(profile, channel)
}
