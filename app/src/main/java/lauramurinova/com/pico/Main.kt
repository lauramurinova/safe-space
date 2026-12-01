package lauramurinova.com.pico

import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import lauramurinova.com.pico.content.HomePage
import lauramurinova.com.pico.content.SafeSpaceStage
import lauramurinova.com.pico.content.SafeSpaceState

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                HomePage()
            }
        }

        Stage(
            id = SafeSpaceState.STAGE_ID,
            immersion = Immersion(default = 100),
            upperLimbRenderMode = UpperLimbRenderMode.Default,
        ) {
            PicoTheme {
                SafeSpaceStage()
            }
        }
    }
