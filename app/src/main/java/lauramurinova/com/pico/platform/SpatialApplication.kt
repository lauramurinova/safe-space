package lauramurinova.com.pico.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import lauramurinova.com.pico.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
