package io.github.max786.sidebook.capture

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.view.Surface
import androidx.compose.ui.unit.IntRect
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One EGL context for a whole session of screen sharing. Everything here belongs to one thread. */
internal class Egl {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext

    /** One pixel in memory. Keeps the context current while nothing is being encoded. */
    private val idle: EGLSurface

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize ${error()}" }
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            // Without this, some encoders refuse the frames or get the colours wrong.
            EGLExt.EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0) { "eglChooseConfig ${error()}" }
        config = checkNotNull(configs[0])
        val gles2 = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, gles2, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext ${error()}" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        use(idle)
    }

    fun windowSurface(surface: Surface): EGLSurface {
        val result = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(result != null && result != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface ${error()}" }
        return result
    }

    /** Runs [draw] into [target] and shows the result there, stamped with the time [timeNs]. */
    fun drawInto(target: EGLSurface, timeNs: Long, draw: () -> Unit) {
        use(target)
        draw()
        EGLExt.eglPresentationTimeANDROID(display, target, timeNs)
        EGL14.eglSwapBuffers(display, target)
        use(idle)
    }

    fun destroy(surface: EGLSurface) {
        use(idle)
        EGL14.eglDestroySurface(display, surface)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        // The display itself is shared with the rest of the app, so it is not terminated.
    }

    private fun use(surface: EGLSurface) = check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent ${error()}" }

    private fun error() = "0x" + EGL14.eglGetError().toString(16)
}

/** Draws a part of the screen picture, or reads it back as a bitmap. */
internal class ScreenPainter {
    /** The texture that receives the screen. */
    val texture: Int
    private val program: Int
    private val aPosition: Int
    private val aTexture: Int
    private val uMatrix: Int
    private val corners = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val part = floats(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)

    init {
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] == 1) { GLES20.glGetProgramInfoLog(program) }
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexture = GLES20.glGetAttribLocation(program, "aTexture")
        uMatrix = GLES20.glGetUniformLocation(program, "uMatrix")

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(EXTERNAL, texture)
        GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    /** Fills the current surface, [width] x [height], with the part [region] of a screen of [screen] size. */
    fun draw(matrix: FloatArray, region: IntRect, screen: ScreenSize, width: Int, height: Int, upsideDown: Boolean = false) {
        val left = region.left / screen.width.toFloat()
        val right = region.right / screen.width.toFloat()
        // Textures count from the bottom.
        val top = 1f - region.top / screen.height.toFloat()
        val bottom = 1f - region.bottom / screen.height.toFloat()
        val first = if (upsideDown) top else bottom
        val last = if (upsideDown) bottom else top
        part.clear()
        part.put(left).put(first).put(right).put(first).put(left).put(last).put(right).put(last)
        part.position(0)

        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(EXTERNAL, texture)
        GLES20.glUniformMatrix4fv(uMatrix, 1, false, matrix, 0)
        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glEnableVertexAttribArray(aTexture)
        GLES20.glVertexAttribPointer(aTexture, 2, GLES20.GL_FLOAT, false, 0, part)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Whether there is nothing but black, going by a thousand points. */
    fun isBlack(matrix: FloatArray, screen: ScreenSize): Boolean {
        val colors = IntArray(40 * 25)
        read(matrix, screen, 40, 25).getPixels(colors, 0, 40, 0, 0, 40, 25)
        return colors.all { it and 0xFFFFFF == 0 }
    }

    /** The whole screen, at full size unless told otherwise. */
    fun read(matrix: FloatArray, screen: ScreenSize, width: Int = screen.width, height: Int = screen.height): Bitmap {
        val ids = IntArray(2)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glGenFramebuffers(1, ids, 1)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, ids[1])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, ids[0], 0)
        try {
            check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer is not complete" }
            // Pixels are read from the bottom row up, so the picture is drawn upside down.
            draw(matrix, IntRect(0, 0, screen.width, screen.height), screen, width, height, upsideDown = true)
            val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(pixels)
                setHasAlpha(false)
            }
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, ids, 1)
            GLES20.glDeleteTextures(1, ids, 0)
        }
    }

    fun release() {
        GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        GLES20.glDeleteProgram(program)
    }

    private fun shader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        check(compiled[0] == 1) { GLES20.glGetShaderInfoLog(shader) }
        return shader
    }

    private fun floats(vararg values: Float) =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            position(0)
        }

    private companion object {
        const val EXTERNAL = GLES11Ext.GL_TEXTURE_EXTERNAL_OES

        const val VERTEX = """
            attribute vec2 aPosition;
            attribute vec2 aTexture;
            uniform mat4 uMatrix;
            varying highp vec2 vTexture;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexture = (uMatrix * vec4(aTexture, 0.0, 1.0)).xy;
            }"""

        // With mediump, single pixels cannot be told apart on a screen wider than about 2000 pixels.
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES sScreen;
            varying highp vec2 vTexture;
            void main() { gl_FragColor = vec4(texture2D(sScreen, vTexture).rgb, 1.0); }"""
    }
}
