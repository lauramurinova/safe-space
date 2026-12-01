package lauramurinova.com.pico.content

import androidx.compose.runtime.mutableStateOf
import java.io.File

/** Shared between HomePage (produces the splat/model files) and SafeSpaceStage (renders them). */
object SafeSpaceState {
    const val STAGE_ID = "SafeSpaceStage"
    val splatFile = mutableStateOf<File?>(null)
    val dogModelFile = mutableStateOf<File?>(null)
}
