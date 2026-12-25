package org.applebush.lidarr

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import org.applebush.lidarr.data.Images
import org.applebush.lidarr.data.Store

class LidarrApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Images.config = Store(this).config()
    }

    /** Cover art goes through a client that signs requests to the Lidarr server and to no other host. */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { Images.http }
            .respectCacheHeaders(false)   // cover URLs carry lastWrite, so a changed cover is a new URL
            .crossfade(true)
            .build()
}
