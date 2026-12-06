/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.xposed

import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.log.YLog
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
import com.highcapable.yukihookapi.hook.xposed.bridge.event.registerFrameworkEvents
import com.highcapable.yukihookapi.hook.xposed.bridge.event.v101.onModuleLoaded
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.XposedFrameworkError
import io.github.proify.lyricon.cloudprovider.settings.SourceSettings

@YukiHookLibXposedEntry(
    targetApiVersion = 101,
    scope = [Constants.YOUTUBE_MUSIC_PACKAGE_NAME],
    staticScope = false
)
open class HookEntry : YukiHookXposedModule {

    override fun onHook() {

        YukiHook.encase {
            loadApp(excludeSelf = true, CloudProvider)
        }
    }

    override fun onInit() {
        YukiHook.configure {
            logging {
                tag = "CloudProvider "
            }
        }
        registerFrameworkEvents {
            onModuleLoaded { param ->
                if (param.isSystemServer) return@onModuleLoaded
                SourceSettings.bindHostPreferences {
                    try {
                        if (frameworkProperties and XposedInterface.PROP_CAP_REMOTE == 0L) null
                        else getRemotePreferences(SourceSettings.GROUP)
                    } catch (e: XposedFrameworkError) {
                        YLog.debug(tag = "CloudProvider", msg = "Could not read cloud source settings")
                        null
                    }
                }
            }
        }
    }
}
