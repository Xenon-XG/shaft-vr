/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package ceui.pixiv.ui.vr

import android.content.Context
import android.content.Intent
import android.net.Uri
import ceui.lisa.download.IllustDownload
import ceui.lisa.utils.Params
import ceui.pixiv.api.model.Illust
import ceui.pixiv.imageloader.PageImageSourceResolver
import ceui.pixiv.imageloader.awaitFile
import io.xenon.shaftvr.GalleryActivity
import kotlinx.coroutines.runBlocking

/**
 * Internal bridge. Never accept shared URLs or paths from exported intents: the
 * artwork and its authorization have already been resolved in the Shaft viewer.
 */
class ShaftGalleryActivity : GalleryActivity() {
    override fun initialIndex(): Int = intent.getIntExtra(START, 0)

    @Suppress("DEPRECATION")
    override fun initialPages(): List<Page> {
        val work = intent.getSerializableExtra(WORK) as? Illust ?: return emptyList()
        if (!canShow(work)) return emptyList()
        val offset = intent.getIntExtra(OFFSET, 0)
        val app = applicationContext
        val count = intent.getIntExtra(COUNT, 1).coerceIn(1, WINDOW)
        val preview = !work.isR18File() && !work.isSensitive()
        return List(count) { localPage ->
            val page = localPage + offset
            val title = if (work.page_count > count) {
                "P${page + 1} / ${work.page_count}  ·  ${work.title.orEmpty()}"
            } else {
                work.title ?: "Shaft VR"
            }
            Page(title, preview) { thumbnail ->
                // Executed only by the gallery's interruptible page/wing workers. Remote
                // loads follow the app's own image pipeline; snapshots stay local.
                val resolution = if (thumbnail) Params.IMAGE_RESOLUTION_MEDIUM else Params.IMAGE_RESOLUTION_ORIGINAL
                val url = IllustDownload.getUrl(work, localPage, resolution)
                runBlocking {
                    PageImageSourceResolver.resolve(app, work, page, url, isOriginal = !thumbnail)
                        .awaitFile(app)
                        ?.let { Uri.fromFile(it) }
                }
            }
        }
    }

    companion object {
        private const val WORK = "vr.authorizedWork"
        private const val START = "vr.initialPage"
        private const val COUNT = "vr.pageCount"
        private const val OFFSET = "vr.pageOffset"
        private const val WINDOW = 121

        fun canShow(work: Illust): Boolean =
            !work.isGif() && work.visible != false && work.is_muted != true && !work.isDisabled()

        fun open(context: Context, work: Illust, selected: Int) {
            if (!canShow(work)) return
            // Do not put images in Binder. Cap exceptionally long serialised works to
            // a window around the selected page; keep original indices for the download index.
            val total = work.page_count.coerceAtLeast(1)
            val count = total.coerceAtMost(WINDOW)
            val start = selected.coerceIn(0, total - 1)
            val offset = (start - WINDOW / 2).coerceIn(0, total - count)
            val portable = work.copy(
                caption = null,
                tags = work.tags?.take(64),
                meta_pages = work.meta_pages?.drop(offset)?.take(count),
            )
            context.startActivity(
                Intent(context, ShaftGalleryActivity::class.java)
                    .putExtra(WORK, portable)
                    .putExtra(START, start - offset)
                    .putExtra(OFFSET, offset)
                    .putExtra(COUNT, count),
            )
        }
    }
}
