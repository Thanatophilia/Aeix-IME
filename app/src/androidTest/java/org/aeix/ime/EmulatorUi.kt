package org.aeix.ime

import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Recover only the unrelated Pixel Launcher ANR seen in the stock API 35 emulator. */
internal object EmulatorUi {
    fun prepare(device: UiDevice) {
        device.registerWatcher("Pixel Launcher ANR") {
            if (!device.hasObject(By.pkg("android").text("Pixel Launcher isn't responding"))) false
            else {
                val output = File(InstrumentationRegistry.getInstrumentation().targetContext
                    .getExternalFilesDir(null), "aeix-tests/emulator-launcher-anr.png")
                output.parentFile!!.mkdirs()
                device.takeScreenshot(output)
                val close = device.findObject(By.res("android", "aerr_close"))
                if (close == null) false else { close.click(); true }
            }
        }
        device.runWatchers()
    }
}
