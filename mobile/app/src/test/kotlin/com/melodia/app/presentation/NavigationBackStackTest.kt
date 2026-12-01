package com.melodia.app.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationBackStackTest {

    @Test
    fun pushAndPop_preservesOriginatingScreenAcrossDetailRoutes() {
        val backStack = NavigationBackStack<Screen>(Screen.Home)

        backStack.switchRoot(Screen.Search)
        backStack.push(Screen.ArtistDetail("a1"))
        backStack.push(Screen.AlbumDetail("al1"))

        assertEquals(Screen.AlbumDetail("al1"), backStack.current)
        assertTrue(backStack.canPop)

        assertTrue(backStack.pop())
        assertEquals(Screen.ArtistDetail("a1"), backStack.current)
        assertTrue(backStack.canPop)

        assertTrue(backStack.pop())
        assertEquals(Screen.Search, backStack.current)
        assertFalse(backStack.canPop)

        assertFalse(backStack.pop())
        assertEquals(Screen.Search, backStack.current)
    }

    @Test
    fun push_avoidsDuplicateConsecutiveEntry() {
        val backStack = NavigationBackStack<Screen>(Screen.Home)

        backStack.push(Screen.ArtistDetail("a1"))
        val depthAfterFirstPush = backStack.size

        backStack.push(Screen.ArtistDetail("a1"))
        assertEquals(depthAfterFirstPush, backStack.size)
        assertEquals(Screen.ArtistDetail("a1"), backStack.current)

        assertTrue(backStack.pop())
        assertEquals(Screen.Home, backStack.current)
        assertFalse(backStack.canPop)
    }

    @Test
    fun switchRoot_clearsDetailStackToSelectedTab() {
        val backStack = NavigationBackStack<Screen>(Screen.Home)

        backStack.switchRoot(Screen.Search)
        backStack.push(Screen.ArtistDetail("a1"))
        assertEquals(2, backStack.size)

        backStack.switchRoot(Screen.Library)
        assertEquals(Screen.Library, backStack.current)
        assertEquals(1, backStack.size)
        assertFalse(backStack.canPop)
    }

    @Test
    fun replaceAll_resetsEntireStackToSingleScreen() {
        val backStack = NavigationBackStack<Screen>(Screen.Splash)
        backStack.push(Screen.Onboarding)
        backStack.push(Screen.Auth)
        backStack.push(Screen.OfflineDownloads)

        backStack.replaceAll(Screen.Home)
        assertEquals(Screen.Home, backStack.current)
        assertEquals(1, backStack.size)
        assertFalse(backStack.canPop)
    }
}
