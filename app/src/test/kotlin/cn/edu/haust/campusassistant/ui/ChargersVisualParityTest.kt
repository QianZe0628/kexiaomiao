package cn.edu.haust.campusassistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.KeXiaoMiaoTheme
import cn.edu.haust.campusassistant.data.ChargerSnapshot
import cn.edu.haust.campusassistant.feature.chargers.ChargersContent
import cn.edu.haust.campusassistant.feature.chargers.ChargersUiState
import cn.edu.haust.scraper.chargers.ChargerConnector
import cn.edu.haust.scraper.chargers.ChargerSiteDetailResponse
import cn.edu.haust.scraper.chargers.ChargerSiteRow
import cn.edu.haust.scraper.chargers.ChargerStationItem
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChargersVisualParityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState(withDetail: Boolean = false): ChargersUiState {
        val rows = listOf(
            ChargerSiteRow(
                key = "zzsx|河科大开元校区乾园8|a1",
                provider = "zzsx",
                providerName = "双新电器",
                name = "乾园8号楼",
                rawName = "河科大开元校区乾园8",
                areaId = "a1",
                zoneLabel = "北区",
                deviceCount = 3,
                totalPorts = 30,
                freePorts = 12,
                chargingPorts = 18,
                maxElapsedMinutes = 240,
                distanceMeters = 180,
                lat = 34.607,
                lng = 112.416,
                full = false,
            ),
            ChargerSiteRow(
                key = "isfdz|河科大小北门大功率1|a2",
                provider = "isfdz",
                providerName = "大功率快充",
                name = "小北门大功率1",
                rawName = "河科大小北门大功率1",
                areaId = "a2",
                zoneLabel = null,
                deviceCount = 2,
                totalPorts = 16,
                freePorts = 0,
                chargingPorts = 16,
                maxElapsedMinutes = 510,
                distanceMeters = 420,
                lat = 34.611,
                lng = 112.418,
                full = true,
            ),
        )
        val detail = if (withDetail) {
            ChargerSiteDetailResponse(
                name = "河科大开元校区乾园8",
                provider = "zzsx",
                totalPorts = 10,
                freePorts = 4,
                chargingPorts = 6,
                devices = listOf(
                    ChargerStationItem(
                        provider = "zzsx",
                        stationId = "QY8-01",
                        name = "河科大开元校区乾园8",
                        totalPorts = 10,
                        freePorts = 4,
                        connectors = listOf(
                            ChargerConnector("01", "AVAILABLE"),
                            ChargerConnector("02", "CHARGING", elapsedMinutes = 180.0),
                            ChargerConnector("03", "CHARGING", elapsedMinutes = 420.0),
                            ChargerConnector("04", "AVAILABLE"),
                            ChargerConnector("05", "FAULT"),
                            ChargerConnector("06", "OFFLINE"),
                        ),
                    ),
                ),
            )
        } else null
        return ChargersUiState(
            snapshot = ChargerSnapshot(
                rows = rows,
                totalStations = 81,
                totalDevices = 176,
                totalPorts = 1752,
                freePorts = 642,
                chargingPorts = 1088,
                ageSec = 14,
            ),
            favorites = setOf(rows[0].key),
            selectedSite = if (withDetail) rows[0] else null,
            siteDetail = detail,
        )
    }

    @Test
    fun chargersList_lightThemeAndFilterSwitch() {
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground)) {
                    ChargersContent(state = sampleState())
                }
            }
        }
        composeRule.onNodeWithText("充电桩").assertIsDisplayed()
        composeRule.onNodeWithText("服务公告").assertIsDisplayed()
        composeRule.onNodeWithText("开元校区").assertIsDisplayed()
        composeRule.onNodeWithText("电桩遥测在线").assertIsDisplayed()
        composeRule.onNodeWithText("乾园8号楼").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/chargers_list_light.png")

        composeRule.onNodeWithText("仅空闲").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("乾园8号楼").assertIsDisplayed()
    }

    @Test
    fun chargersSiteDetail_darkTheme() {
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground)) {
                    ChargersContent(state = sampleState(withDetail = true))
                }
            }
        }
        composeRule.onNodeWithText("设备 QY8-01").assertIsDisplayed()
        composeRule.onNodeWithText("推荐 01 号口").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/chargers_detail_dark.png")
    }

    @Test
    fun chargersPortDetail_darkTheme() {
        val state = sampleState(withDetail = true)
        val device = state.siteDetail!!.devices.first()
        val chargingPort = device.connectors!!.first { it.connectorId == "03" }
        composeRule.setContent {
            KeXiaoMiaoTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(IrisKeepsake.palette.ground)) {
                    ChargersContent(
                        state = state,
                        initialPort = device to chargingPort,
                    )
                }
            }
        }
        composeRule.onNodeWithText("乾园8号楼 · 03号口").assertIsDisplayed()
        composeRule.onNodeWithText("充电实况岛（流体云 / 超级岛）").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/snapshots/images/chargers_port_detail_dark.png")
    }
}
