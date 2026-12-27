package com.imkolganov.datagate.ui.tv

import android.app.Application
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.imkolganov.datagate.ui.screens.connect.VpnStatusScreen
import com.imkolganov.datagate.ui.theme.DataGateAndroidTheme
import com.imkolganov.datagate.vpn.VpnStatusUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The home screen with the holiday decorations on, driven only by the remote's D-pad. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w960dp-h540dp-land-television")
class NewYearTvRemoteTest {

    @get:Rule
    val compose = createComposeRule()

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(600)
    }

    @Test
    fun `remote reaches the bell from the connect button and comes back`() {
        val connect = FocusRequester()
        var connects = 0
        // The screen animates for ever, so time is advanced by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalIsTelevision provides true) {
                DataGateAndroidTheme(darkTheme = true, newYear = true) {
                    VpnStatusScreen(
                        state = VpnStatusUiState(hasVpnPermission = true),
                        onConnectClick = { connects++ },
                        onDisconnectClick = {},
                        primaryFocusRequester = connect,
                        cornerAction = {
                            IconButton(onClick = {}, modifier = Modifier.testTag("bell").tvFocusBorder()) {
                                Text("bell")
                            }
                        },
                    )
                    LaunchedEffect(Unit) { connect.requestFocus() }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)

        press(Key.DirectionCenter)
        check(connects == 1) { "the connect button did not take the OK key" }

        repeat(4) { press(Key.DirectionUp) }
        repeat(2) { press(Key.DirectionLeft) }
        compose.onNodeWithTag("bell").assertIsFocused()

        // And back down to the button: OK connects again.
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        check(connects == 2) { "the remote did not return to the connect button" }
    }
}
