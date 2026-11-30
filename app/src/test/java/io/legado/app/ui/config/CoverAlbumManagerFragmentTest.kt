package io.legado.app.ui.config

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.fragment.app.FragmentActivity
import io.legado.app.R
import io.legado.app.help.config.ForkAlbumTestApplication
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ForkAlbumTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverAlbumManagerFragmentTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun openingManagerRendersControlsAndOpensCreateDialog() {
        Robolectric.buildActivity(FragmentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, CoverAlbumManagerFragment())
                .commitNow()
            compose.onNodeWithText(activity.getString(R.string.album_import)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(R.string.album_create))
                .assertIsDisplayed().performClick()
            compose.onNodeWithText(activity.getString(R.string.album_name)).assertIsDisplayed()
        }
    }
}
