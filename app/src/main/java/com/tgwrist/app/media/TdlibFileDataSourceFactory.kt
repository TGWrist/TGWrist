package com.tgwrist.app.media

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource

@UnstableApi
class TdlibFileDataSourceFactory : DataSource.Factory {
    override fun createDataSource(): DataSource = TdlibFileDataSource()
}
