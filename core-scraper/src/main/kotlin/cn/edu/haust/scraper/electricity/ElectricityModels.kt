package cn.edu.haust.scraper.electricity

import kotlinx.serialization.Serializable

@Serializable
data class DormRoomSelection(
    val campusId: String,
    val campusName: String,
    val buildingId: String,
    val buildingName: String,
    val floorId: String = "",
    val floorName: String = "",
    val roomId: String,
    val roomName: String,
)

@Serializable
data class DormOption(val id: String, val name: String)

@Serializable
data class DormPowerBalance(
    val roomLabel: String,
    val remainKwh: Double?,
    val remainYuan: Double?,
    val rawStatus: String = "",
    val fetchedAtEpochMs: Long = 0L,
)

@Serializable
data class AirconSelection(
    val areaId: String,
    val areaName: String,
    val buildingId: String,
    val buildingName: String,
    val floorId: String,
    val floorName: String,
    val roomId: String,
    val roomName: String,
)

@Serializable
data class AirconBalance(
    val roomLabel: String,
    val remainYuan: Double?,
    val remainKwh: Double?,
    val rawStatus: String = "",
    val fetchedAtEpochMs: Long = 0L,
)

sealed interface OptionParseResult {
    data class Ok(val options: List<DormOption>) : OptionParseResult
    data class AuthRequired(val message: String) : OptionParseResult
    data class Failure(val message: String) : OptionParseResult
}
