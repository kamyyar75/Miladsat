package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.ChannelItem
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.TransponderItem

@Entity(tableName = "receivers")
data class ReceiverEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val ipAddress: String,
    val controlPort: Int,
    val streamPort: Int,
    val protocolName: String,
    val streamUrlOverride: String = "",
    val lastConnectedAt: Long = 0L
) {
    fun toModel(): ReceiverProfile = ReceiverProfile(
        id = id,
        name = name,
        ipAddress = ipAddress,
        controlPort = controlPort,
        streamPort = streamPort,
        protocol = runCatching { ReceiverProtocol.valueOf(protocolName) }
            .getOrDefault(ReceiverProtocol.GMSCREEN_TCP),
        streamUrlOverride = streamUrlOverride,
        lastConnectedAt = lastConnectedAt
    )

    companion object {
        fun fromModel(model: ReceiverProfile) = ReceiverEntity(
            id = model.id,
            name = model.name,
            ipAddress = model.ipAddress,
            controlPort = model.controlPort,
            streamPort = model.streamPort,
            protocolName = model.protocol.name,
            streamUrlOverride = model.streamUrlOverride,
            lastConnectedAt = model.lastConnectedAt
        )
    }
}

@Entity(tableName = "transponders")
data class TransponderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val satelliteId: String,
    val frequencyMhz: Int,
    val polarization: String,
    val symbolRateKbps: Int,
    val fec: String = "3/4",
    val noteFa: String = ""
) {
    fun toModel() = TransponderItem(
        id = id,
        satelliteId = satelliteId,
        frequencyMhz = frequencyMhz,
        polarization = polarization,
        symbolRateKbps = symbolRateKbps,
        fec = fec,
        noteFa = noteFa,
        isCustom = true
    )
}

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val compositeKey: String,
    val receiverId: Long,
    val channelId: String,
    val number: Int,
    val name: String,
    val satellite: String,
    val transponder: String,
    val streamUrl: String,
    val serviceRef: String,
    val isHd: Boolean,
    val isScrambled: Boolean,
    val isFavorite: Boolean,
    val isRadio: Boolean
) {
    fun toModel() = ChannelItem(
        id = channelId,
        number = number,
        name = name,
        satellite = satellite,
        transponder = transponder,
        streamUrl = streamUrl,
        serviceRef = serviceRef,
        isHd = isHd,
        isScrambled = isScrambled,
        isFavorite = isFavorite,
        isRadio = isRadio
    )

    companion object {
        fun fromModel(receiverId: Long, item: ChannelItem) = ChannelEntity(
            compositeKey = "${receiverId}_${item.id}",
            receiverId = receiverId,
            channelId = item.id,
            number = item.number,
            name = item.name,
            satellite = item.satellite,
            transponder = item.transponder,
            streamUrl = item.streamUrl,
            serviceRef = item.serviceRef,
            isHd = item.isHd,
            isScrambled = item.isScrambled,
            isFavorite = item.isFavorite,
            isRadio = item.isRadio
        )
    }
}
