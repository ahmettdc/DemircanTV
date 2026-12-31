package com.demircantv.app.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSpec
import java.io.ByteArrayOutputStream

/**
 * Keeps the first few KB of the first transfer that delivered data (the stream, or an HLS
 * playlist), fed by a TeeDataSource. When Media3 cannot read a source, these bytes say what the
 * provider sent, without opening another connection.
 */
@OptIn(UnstableApi::class)
class HeadRecorder(private val limit: Int = 4096) : DataSink {
    private val buffer = ByteArrayOutputStream()
    private var recording = false
    private var done = false

    @Synchronized
    fun reset() {
        buffer.reset()
        recording = false
        done = false
    }

    @Synchronized
    fun bytes(): ByteArray = buffer.toByteArray()

    @Synchronized
    override fun open(dataSpec: DataSpec) {
        recording = !done
    }

    @Synchronized
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        if (!recording) return
        val n = minOf(length, limit - this.buffer.size())
        if (n > 0) this.buffer.write(buffer, offset, n)
        if (this.buffer.size() >= limit) {
            recording = false
            done = true
        }
    }

    @Synchronized
    override fun close() {
        if (recording && buffer.size() > 0) done = true
        recording = false
    }
}
