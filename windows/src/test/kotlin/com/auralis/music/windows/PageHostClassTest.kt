package com.auralis.music.windows

import kotlin.test.Test

/** The page host's classes load (a local class once compiled to an illegal method name and crashed the app). */
class PageHostClassTest {
    @Test fun pageHostClassesLoad() {
        Class.forName("com.auralis.music.windows.PageHostKt")
        Class.forName("com.auralis.music.windows.PageSlot")
        Class.forName("com.auralis.music.windows.AuralisDesktopAppKt")
    }
}
