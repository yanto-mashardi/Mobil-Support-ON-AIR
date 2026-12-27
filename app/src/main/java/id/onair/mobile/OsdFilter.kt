package id.onair.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES20.*
import android.opengl.GLUtils
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.utils.gl.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * A RootEncoder ALL-mode video filter. It runs after camera rotation and before
 * the encoder/preview viewport. All bitmap, GL and clock work belongs to the GL
 * thread, independent of the activity/preview surface and the network.
 */
class OsdFilter(private val config: OsdConfig, initialGeometry: OsdGeometry) : BaseFilterRender() {
    @Volatile private var geometry = initialGeometry
    fun updateGeometry(value: OsdGeometry) { geometry = value }

    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)); position(0)
        }
    private var program = 0
    private var positionAttr = 0
    private var uvAttr = 0
    private var videoUniform = 0
    private var osdUniform = 0
    private val texture = IntArray(1)
    private var bitmap: Bitmap? = null
    private var drawnGeometry: OsdGeometry? = null
    private var drawnLines: Map<OsdCorner, List<String>>? = null
    private var lastSecond = Long.MIN_VALUE
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    override fun initGlFilter(context: Context) {
        program = GlUtil.createProgram(
            """
            attribute vec2 aPosition;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() { gl_Position = vec4(aPosition, 0.0, 1.0); vUv = aUv; }
            """.trimIndent(),
            """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uVideo;
            uniform sampler2D uOsd;
            void main() {
                vec4 video = texture2D(uVideo, vUv);
                vec4 osd = texture2D(uOsd, vec2(vUv.x, 1.0 - vUv.y));
                gl_FragColor = vec4(osd.rgb + video.rgb * (1.0 - osd.a), 1.0);
            }
            """.trimIndent()
        )
        check(program != 0) { "OSD GL shader failed" }
        positionAttr = glGetAttribLocation(program, "aPosition")
        uvAttr = glGetAttribLocation(program, "aUv")
        videoUniform = glGetUniformLocation(program, "uVideo")
        osdUniform = glGetUniformLocation(program, "uOsd")
        glGenTextures(1, texture, 0)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        // Reuse an RGBA bitmap and texture; at most 720p worth of pixels, even at 1080p.
        val g = geometry
        val scale = minOf(1f, 1280f / maxOf(g.outputWidth, g.outputHeight))
        bitmap = Bitmap.createBitmap((g.outputWidth * scale).roundToInt().coerceAtLeast(1),
            (g.outputHeight * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap!!, 0)
        drawnGeometry = null
        drawnLines = null
        lastSecond = Long.MIN_VALUE
    }

    override fun drawFilter() {
        val g = geometry
        val now = System.currentTimeMillis()
        if (drawnGeometry != g || lastSecond != now / 1000) {
            lastSecond = now / 1000
            val lines = config.lines(now)
            if (drawnGeometry != g || drawnLines != lines) {
                redraw(g, lines)
                drawnGeometry = g
                drawnLines = lines
            }
        }
        glUseProgram(program)
        vertices.position(0)
        glVertexAttribPointer(positionAttr, 2, GL_FLOAT, false, 16, vertices)
        glEnableVertexAttribArray(positionAttr)
        vertices.position(2)
        glVertexAttribPointer(uvAttr, 2, GL_FLOAT, false, 16, vertices)
        glEnableVertexAttribArray(uvAttr)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, getPreviousTexId())
        glUniform1i(videoUniform, 0)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        glUniform1i(osdUniform, 1)
    }

    private fun redraw(g: OsdGeometry, lines: Map<OsdCorner, List<String>>) {
        val b = bitmap ?: return
        b.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(b)
        // Draw using output pixels, inverse-map the viewport so crop doesn't cut text
        // and non-square source/target aspect ratios don't distort letters.
        canvas.scale(b.width.toFloat() / g.viewport.width, b.height.toFloat() / g.viewport.height)
        canvas.translate(-g.viewport.x.toFloat(), -g.textureTop)
        val visibleW = g.right - g.left
        val visibleH = g.bottom - g.top
        val margin = maxOf(5f, minOf(g.outputWidth, g.outputHeight) * 0.025f)
            .coerceAtMost(minOf(visibleW, visibleH) / 8f)
        val normalSize = config.size * minOf(g.outputWidth, g.outputHeight) / 720f
        paint.color = config.color.argb
        for ((corner, group) in lines) {
            paint.textSize = normalSize
            // Avoid horizontal collisions when another label shares the same edge.
            val opposite = lines.keys.any { it.bottom == corner.bottom && it.right != corner.right }
            val availableWidth = ((visibleW - 2 * margin) / (if (opposite) 2f else 1f) -
                if (opposite) margin else 0f).coerceAtLeast(1f)
            val widest = group.maxOf { paint.measureText(it) }
            val heightLimit = (visibleH - 2 * margin) / (group.size * 1.25f * 2f)
            paint.textSize = minOf(normalSize, normalSize * availableWidth / widest.coerceAtLeast(1f),
                heightLimit).coerceAtLeast(1f)
            if (config.shadow) paint.setShadowLayer(paint.textSize * 0.12f, 1f, 1f,
                if (config.color == OsdColor.BLACK) Color.WHITE else Color.BLACK)
            else paint.clearShadowLayer()
            paint.textAlign = if (corner.right) Paint.Align.RIGHT else Paint.Align.LEFT
            val x = if (corner.right) g.right - margin else g.left + margin
            val step = paint.fontSpacing
            val first = if (corner.bottom) g.bottom - margin - paint.descent() - step * (group.size - 1)
                else g.top + margin - paint.ascent()
            group.forEachIndexed { index, line -> canvas.drawText(line, x, first + index * step, paint) }
        }
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, b)
    }

    override fun disableResources() {
        glDisableVertexAttribArray(positionAttr)
        glDisableVertexAttribArray(uvAttr)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    override fun release() {
        if (program != 0) glDeleteProgram(program)
        if (texture[0] != 0) glDeleteTextures(1, texture, 0)
        program = 0
        texture[0] = 0
        bitmap?.recycle()
        bitmap = null
        drawnGeometry = null
        drawnLines = null
    }
}
