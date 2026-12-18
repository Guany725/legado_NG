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

    @Test fun bottomIconsOpenAndSwitchPages() {
        Robolectric.buildActivity(FragmentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, BottomIconsFragment()).commitNow()
            compose.onNodeWithText("阅读页").performClick()
            compose.onNodeWithText(activity.getString(R.string.chapter_list)).assertIsDisplayed()
            compose.onNodeWithText("图标包").performClick()
            compose.onNodeWithText("新建图标包").assertIsDisplayed()
        }
    }

    @Test fun archiveAndRedIconKeys() {
        val store = io.legado.app.help.config.BottomIconStore
        org.junit.Assert.assertEquals("bookshelf_selected", store.externalKey("icons/bookshelf_selected.png"))
        org.junit.Assert.assertEquals("my_normal", store.externalKey("settings_unselected.svg"))
        org.junit.Assert.assertEquals("discovery_selected", store.externalKey("featureActive.png"))
        org.junit.Assert.assertEquals("rss_normal", store.externalKey("subscription.png"))
        org.junit.Assert.assertNull(store.externalKey("unknown.png"))
    }
}
