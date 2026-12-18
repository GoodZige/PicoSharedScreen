package com.picosharedscreen.spatialsync

import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.picosharedscreen.spatialsync.sync.STAGE_ID
import com.picosharedscreen.spatialsync.sync.STUDIO_HUB_WINDOW_ID
import com.picosharedscreen.spatialsync.ui.ControlWindowContent
import com.picosharedscreen.spatialsync.ui.LauncherBootstrapContent
import com.picosharedscreen.spatialsync.ui.RoomSyncStageContent

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                LauncherBootstrapContent()
            }
        }
        WindowContainer(
            id = STUDIO_HUB_WINDOW_ID,
            form = Form.Planar,
            defaultSize = WindowContainerSize(980.dp, 620.dp),
            resizeType = ContainerResizeType.ContentSize,
            enableMaterialBackground = true,
            worldScale = WorldScale.Fixed
        ) {
            PicoTheme {
                ControlWindowContent()
            }
        }
        Stage(id = STAGE_ID) {
            PicoTheme {
                RoomSyncStageContent()
            }
        }
    }
