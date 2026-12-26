package com.rpbritton.mapapp

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun routesAndSettingsTabsRender() {
        compose.onNodeWithContentDescription("Routes").performClick()
        compose.onAllNodesWithText("Routes").onFirst().assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("profiles.yaml").assertIsDisplayed()
        compose.onNodeWithText("MAP DATA").assertExists()
        compose.onNodeWithText("STORAGE").assertExists()
    }
}
