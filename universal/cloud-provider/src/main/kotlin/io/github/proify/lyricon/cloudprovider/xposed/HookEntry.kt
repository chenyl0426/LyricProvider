/*
 * Copyright 2026 Proify, Tomakino
 * Modified in the chenyl0426/LyricProvider fork for YouTube Music bilingual lyrics.
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.cloudprovider.xposed

import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule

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
    }
}
