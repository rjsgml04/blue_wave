package mobile.example.bluewave.game.core

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// OpenGL ES 3.0 배치 2D 렌더러 (GL 스레드 전용). begin() -> scene.draw(gfx) -> end()
// - 도형/이미지를 삼각형 정점으로 모아 한 번에 그린다. 도형은 u < 0으로 구분.
// - 변환 행렬은 CPU에서 정점마다 곱한다. (배치가 끊기지 않는다.)
// - 알파 미리 곱한 색, 블렌딩 (ONE, ONE_MINUS_SRC_ALPHA). Paint의 xfermode가 있으면 더하기 블렌딩.
class Gfx {

    // ───────── GL 객체 ─────────
    private var program = 0
    private var vao = 0
    private var vbo = 0
    private var viewLoc = 0
    private var boundTexture = 0
    private var additive = false

    private val vertexData = FloatArray(MAX_VERTS * FLOATS)
    private val vertexBuffer = ByteBuffer.allocateDirect(MAX_VERTS * FLOATS * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var count = 0   // 모아 둔 정점 수

    // Bitmap -> 텍스처 번호 (컨텍스트가 새로 만들어지면 비움)
    private val textures = HashMap<Bitmap, Int>()

    // 글씨 텍스처 (textW/ascent는 생성 시 한 번만 측정)
    private class TextTex(val id: Int, val w: Int, val h: Int, val pad: Float, val textW: Float, val ascent: Float)

    // 캐시 키 (조회는 probe를 재사용해 할당 없음)
    private class TextKey(var str: String, var size: Float, var style: Int, var shadow: Boolean, var scale: Float) {
        override fun equals(other: Any?) = other is TextKey && str == other.str && size == other.size &&
            style == other.style && shadow == other.shadow && scale == other.scale
        override fun hashCode() = ((str.hashCode() * 31 + size.hashCode()) * 31 + style) * 31 + (if (shadow) 1 else 0) + scale.hashCode() * 7
        fun copy() = TextKey(str, size, style, shadow, scale)
    }
    private val textProbe = TextKey("", 0f, 0, false, 1f)

    // 글씨 텍스처 LRU 캐시
    private val textCache = object : LinkedHashMap<TextKey, TextTex>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TextKey, TextTex>): Boolean {
            if (size <= MAX_TEXTS) return false
            GLES30.glDeleteTextures(1, intArrayOf(eldest.value.id), 0)
            return true
        }
    }

    // ───────── 화면 정보 ─────────
    private var surfaceW = 1
    private var surfaceH = 1
    private var offX = 0f
    private var offY = 0f
    private var worldScale = 1f   // 월드 1단위가 화면 몇 픽셀인지

    // ───────── 변환 / 클립 상태 ─────────
    // 행렬: x' = m0*x + m1*y + m2, y' = m3*x + m4*y + m5
    private var m = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
    // 클립: 화면 픽셀 좌표(왼쪽 위 기준) 사각형
    private var clipL = 0f
    private var clipT = 0f
    private var clipR = 0f
    private var clipB = 0f
    private var stencilOn = false

    private class Snap(val m: FloatArray, val l: Float, val t: Float, val r: Float, val b: Float, val stencil: Boolean)
    private val stack = ArrayList<Snap>()

    private val scratch = FloatArray(2 * (MAX_SEGMENTS + 2))
    private val scratch2 = FloatArray(2 * (MAX_SEGMENTS + 2))

    // ───────── 수명 주기 ─────────

    // GL 컨텍스트 (재)생성 시
    fun onSurfaceCreated() {
        textures.clear()
        textCache.clear()
        boundTexture = 0

        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        viewLoc = GLES30.glGetUniformLocation(program, "uView")

        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        vao = ids[0]
        GLES30.glGenBuffers(1, ids, 0)
        vbo = ids[0]
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, MAX_VERTS * FLOATS * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val stride = FLOATS * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, stride, 0)           // 위치
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 2 * 4)       // 그림 좌표
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 4 * 4)       // 색
        GLES30.glBindVertexArray(0)

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
    }

    // 월드를 비율 유지해 가운데에 놓는다.
    fun onSurfaceChanged(width: Int, height: Int, scale: Float, offsetX: Float, offsetY: Float) {
        surfaceW = width
        surfaceH = height
        worldScale = scale
        offX = offsetX
        offY = offsetY
    }

    // 글씨 해상도 배율
    private val textScale: Float get() = max(1f, worldScale)

    // 프레임 시작: 화면을 지우고 월드 영역만 그리게 설정
    fun begin() {
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glViewport(offX.toInt(), offY.toInt(), (WORLD_WIDTH * worldScale).toInt(), (WORLD_HEIGHT * worldScale).toInt())
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glUseProgram(program)
        GLES30.glUniform2f(viewLoc, WORLD_WIDTH, WORLD_HEIGHT)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)

        m[0] = 1f; m[1] = 0f; m[2] = 0f; m[3] = 0f; m[4] = 1f; m[5] = 0f
        stack.clear()
        stencilOn = false
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        clipL = offX
        clipT = offY
        clipR = offX + WORLD_WIDTH * worldScale
        clipB = offY + WORLD_HEIGHT * worldScale
        additive = false
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        applyScissor()
        boundTexture = 0
    }

    fun end() {
        flush()
        GLES30.glBindVertexArray(0)
    }

    // ───────── 변환 ─────────

    fun save() {
        stack.add(Snap(m.copyOf(), clipL, clipT, clipR, clipB, stencilOn))
    }

    fun restore() {
        val s = stack.removeAt(stack.lastIndex)
        m = s.m
        if (clipL != s.l || clipT != s.t || clipR != s.r || clipB != s.b || stencilOn != s.stencil) {
            flush()
            clipL = s.l; clipT = s.t; clipR = s.r; clipB = s.b
            applyScissor()
            if (stencilOn && !s.stencil) GLES30.glDisable(GLES30.GL_STENCIL_TEST)
            stencilOn = s.stencil
        }
    }

    fun translate(tx: Float, ty: Float) {
        m[2] += m[0] * tx + m[1] * ty
        m[5] += m[3] * tx + m[4] * ty
    }

    fun scale(sx: Float, sy: Float) {
        m[0] *= sx; m[3] *= sx
        m[1] *= sy; m[4] *= sy
    }

    // (px, py) 기준 확대/축소
    fun scale(sx: Float, sy: Float, px: Float, py: Float) {
        translate(px, py)
        scale(sx, sy)
        translate(-px, -py)
    }

    // (px, py) 기준 시계 방향 회전 (도)
    fun rotate(degrees: Float, px: Float, py: Float) {
        val rad = degrees * PI.toFloat() / 180f
        val c = cos(rad)
        val s = sin(rad)
        translate(px, py)
        val a0 = m[0] * c + m[1] * s
        val a1 = -m[0] * s + m[1] * c
        val b0 = m[3] * c + m[4] * s
        val b1 = -m[3] * s + m[4] * c
        m[0] = a0; m[1] = a1; m[3] = b0; m[4] = b1
        translate(-px, -py)
    }

    private fun tx(x: Float, y: Float) = m[0] * x + m[1] * y + m[2]
    private fun ty(x: Float, y: Float) = m[3] * x + m[4] * y + m[5]

    // ───────── 클립 ─────────

    // 사각형 밖 클립 (회전 없는 변환에서만 정확)
    fun clipRect(r: RectF) {
        flush()
        val x1 = offX + tx(r.left, r.top) * worldScale
        val y1 = offY + ty(r.left, r.top) * worldScale
        val x2 = offX + tx(r.right, r.bottom) * worldScale
        val y2 = offY + ty(r.right, r.bottom) * worldScale
        clipL = max(clipL, min(x1, x2))
        clipT = max(clipT, min(y1, y2))
        clipR = min(clipR, max(x1, x2))
        clipB = min(clipB, max(y1, y2))
        applyScissor()
    }

    // 둥근 사각형 클립 (스텐실, 중첩 불가)
    fun clipRoundRect(r: RectF, radius: Float) {
        flush()
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glClearStencil(0)
        GLES30.glClear(GLES30.GL_STENCIL_BUFFER_BIT)
        GLES30.glStencilFunc(GLES30.GL_ALWAYS, 1, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_REPLACE)
        GLES30.glColorMask(false, false, false, false)
        val n = roundRectPoints(scratch, r.left, r.top, r.right, r.bottom, radius)
        fan(r.centerX(), r.centerY(), scratch, n, true, Color.WHITE)
        flush()
        GLES30.glColorMask(true, true, true, true)
        GLES30.glStencilFunc(GLES30.GL_EQUAL, 1, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_KEEP)
        stencilOn = true
    }

    private fun applyScissor() {
        val x = clipL.toInt()
        val w = max(0, ceil(clipR - clipL).toInt())
        val h = max(0, ceil(clipB - clipT).toInt())
        val y = (surfaceH - clipB).toInt()
        GLES30.glScissor(x, y, w, h)
    }

    // ───────── 이미지 ─────────

    // src 부분(null = 전체)을 dst에 그린다. paint의 알파가 곱해진다.
    fun bitmap(bmp: Bitmap, src: Rect?, dst: RectF, paint: Paint? = null) {
        setAdditive(paint?.xfermode != null)   // 빛(glow) 뒤에 그려도 이미지는 보통 방식으로 그려진다.
        val tint = if (paint == null) Color.WHITE else Color.argb(paint.alpha, 255, 255, 255)   // 이미지 원색 유지, 알파만 사용
        textured(textureOf(bmp), dst.left, dst.top, dst.right, dst.bottom,
            (src?.left ?: 0).toFloat() / bmp.width, (src?.top ?: 0).toFloat() / bmp.height,
            (src?.right ?: bmp.width).toFloat() / bmp.width, (src?.bottom ?: bmp.height).toFloat() / bmp.height,
            tint)
    }

    private fun textureOf(bmp: Bitmap): Int = textures.getOrPut(bmp) { uploadTexture(bmp) }

    private fun uploadTexture(bmp: Bitmap): Int {
        flush()   // 쌓인 정점을 먼저 그린다.
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        boundTexture = ids[0]
        return ids[0]
    }

    private fun bindTexture(id: Int) {
        if (boundTexture == id) return
        flush()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        boundTexture = id
    }

    private fun textured(tex: Int, l: Float, t: Float, r: Float, b: Float,
                         u0: Float, v0: Float, u1: Float, v1: Float, color: Int) {
        bindTexture(tex)
        quad(l, t, r, b, u0, v0, u1, v1, color)
    }

    // ───────── 도형 ─────────

    fun rect(l: Float, t: Float, r: Float, b: Float, p: Paint) {
        setBlend(p)
        if (p.style == Paint.Style.STROKE) {
            val w = p.strokeWidth / 2f
            val n = 4
            quadPoints(scratch, l - w, t - w, r + w, b + w)
            quadPoints(scratch2, l + w, t + w, r - w, b - w)
            ring(scratch, scratch2, n, p.color)
        } else {
            quad(l, t, r, b, -1f, -1f, -1f, -1f, p.color)
        }
    }

    fun rect(r: RectF, p: Paint) = rect(r.left, r.top, r.right, r.bottom, p)

    fun roundRect(r: RectF, rx: Float, p: Paint) = roundRect(r.left, r.top, r.right, r.bottom, rx, p)

    fun roundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, p: Paint) {
        setBlend(p)
        if (p.style == Paint.Style.STROKE) {
            val w = p.strokeWidth / 2f
            val n = roundRectPoints(scratch, l - w, t - w, r + w, b + w, rx + w)
            roundRectPoints(scratch2, l + w, t + w, r - w, b - w, max(0f, rx - w))
            ring(scratch, scratch2, n, p.color)
        } else {
            val n = roundRectPoints(scratch, l, t, r, b, rx)
            fan((l + r) / 2f, (t + b) / 2f, scratch, n, true, p.color)
        }
    }

    fun circle(cx: Float, cy: Float, radius: Float, p: Paint) = oval(cx - radius, cy - radius, cx + radius, cy + radius, p)

    fun oval(r: RectF, p: Paint) = oval(r.left, r.top, r.right, r.bottom, p)

    fun oval(l: Float, t: Float, r: Float, b: Float, p: Paint) {
        setBlend(p)
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val rx = (r - l) / 2f
        val ry = (b - t) / 2f
        val seg = segmentsFor(max(rx, ry))
        if (p.style == Paint.Style.STROKE) {
            val w = p.strokeWidth / 2f
            val n = ellipsePoints(scratch, cx, cy, rx + w, ry + w, seg, 0f, 360f)
            ellipsePoints(scratch2, cx, cy, max(0f, rx - w), max(0f, ry - w), seg, 0f, 360f)
            ring(scratch, scratch2, n - 1, p.color)
        } else {
            val n = ellipsePoints(scratch, cx, cy, rx, ry, seg, 0f, 360f)
            fan(cx, cy, scratch, n - 1, true, p.color)
        }
    }

    // 부채꼴 (채우기만). start = 3시 방향 기준 시계 방향 도
    fun arc(r: RectF, start: Float, sweep: Float, p: Paint) {
        setBlend(p)
        val rx = r.width() / 2f
        val ry = r.height() / 2f
        val seg = max(4, (segmentsFor(max(rx, ry)) * sweep / 360f).toInt())
        val n = ellipsePoints(scratch, r.centerX(), r.centerY(), rx, ry, seg, start, sweep)
        fan(r.centerX(), r.centerY(), scratch, n, false, p.color)
    }

    // 굵은 선 (strokeCap = ROUND면 끝이 둥글다)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, p: Paint) {
        setBlend(p)
        val w = p.strokeWidth / 2f
        val dx = x2 - x1
        val dy = y2 - y1
        val len = sqrt(dx * dx + dy * dy)
        if (len > 0f) {
            val nx = -dy / len * w
            val ny = dx / len * w
            tri(x1 + nx, y1 + ny, x1 - nx, y1 - ny, x2 + nx, y2 + ny, p.color)
            tri(x2 + nx, y2 + ny, x1 - nx, y1 - ny, x2 - nx, y2 - ny, p.color)
        }
        if (p.strokeCap == Paint.Cap.ROUND) {
            dot(x1, y1, w, p.color)
            dot(x2, y2, w, p.color)
        }
    }

    // 꺾은선. points = [x0,y0,x1,y1,...]
    fun polyline(points: FloatArray, pointCount: Int, p: Paint) {
        for (i in 0 until pointCount - 1) {
            line(points[i * 2], points[i * 2 + 1], points[i * 2 + 2], points[i * 2 + 3], p)
        }
    }

    // 채운 다각형 (평균점에서 부채꼴로 나누므로 볼록/별 모양만)
    fun polygon(points: FloatArray, pointCount: Int, p: Paint) {
        setBlend(p)
        var cx = 0f
        var cy = 0f
        for (i in 0 until pointCount) {
            cx += points[i * 2]
            cy += points[i * 2 + 1]
        }
        fan(cx / pointCount, cy / pointCount, points, pointCount, true, p.color)
    }

    fun path(path: GPath, p: Paint) {
        if (p.style == Paint.Style.STROKE) polyline(path.points, path.count, p) else polygon(path.points, path.count, p)
    }

    // 가장자리로 갈수록 투명한 빛 (더하기 블렌딩)
    fun glow(cx: Float, cy: Float, radius: Float, color: Int) {
        setAdditive(true)
        val seg = segmentsFor(radius)
        val n = ellipsePoints(scratch, cx, cy, radius, radius, seg, 0f, 360f)
        val edge = color and 0x00FFFFFF   // 같은 색, 알파 0
        for (i in 0 until n - 1) {
            vertex(cx, cy, -1f, -1f, color)
            vertex(scratch[i * 2], scratch[i * 2 + 1], -1f, -1f, edge)
            vertex(scratch[i * 2 + 2], scratch[i * 2 + 3], -1f, -1f, edge)
        }
    }

    // ───────── 글씨 ─────────

    // (x, y) = 글씨 기준선. 정렬은 paint.textAlign
    fun text(str: String, x: Float, y: Float, p: Paint, shadow: Boolean = false) {
        if (str.isEmpty()) return
        setBlend(p)
        val ps = textScale
        textProbe.apply { this.str = str; size = p.textSize; style = p.typeface?.style ?: 0; this.shadow = shadow; scale = ps }
        val tex = textCache[textProbe] ?: makeTextTexture(str, p, shadow, ps).also { textCache[textProbe.copy()] = it }

        val left = when (p.textAlign) {
            Paint.Align.CENTER -> x - tex.textW / 2f
            Paint.Align.RIGHT -> x - tex.textW
            else -> x
        } - tex.pad / ps
        val top = y - (tex.pad - tex.ascent * ps) / ps
        bindTexture(tex.id)
        quad(left, top, left + tex.w / ps, top + tex.h / ps, 0f, 0f, 1f, 1f, p.color)
    }

    private fun makeTextTexture(str: String, src: Paint, shadow: Boolean, ps: Float): TextTex {
        val p = Paint(src).apply {
            textSize = src.textSize * ps
            color = Color.WHITE
            textAlign = Paint.Align.LEFT
            isAntiAlias = true
            clearShadowLayer()   // 그림자는 shadow 옵션으로만 붙인다.
            if (shadow) setShadowLayer(4f * ps, 0f, 2f * ps, Color.argb(200, 0, 20, 40))
        }
        val pad = ceil(8f * ps)
        val fm = p.fontMetrics
        val w = ceil(p.measureText(str) + pad * 2).toInt()
        val h = ceil(fm.descent - fm.ascent + pad * 2).toInt()
        val bmp = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bmp).drawText(str, pad, pad - fm.ascent, p)   // 글씨 그림만 만드는 용도 (화면에는 그리지 않는다)
        val id = uploadTexture(bmp)
        bmp.recycle()
        val base = Paint(src)   // 원래 크기 기준 측정
        return TextTex(id, w, h, pad, base.measureText(str), base.fontMetrics.ascent)
    }

    // ───────── 정점 만들기 ─────────

    private fun setBlend(p: Paint) = setAdditive(p.xfermode != null)

    private fun setAdditive(on: Boolean) {
        if (additive == on) return
        flush()
        additive = on
        if (on) GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE) else GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun vertex(x: Float, y: Float, u: Float, v: Float, color: Int) {
        if (count == MAX_VERTS) flush()
        val a = Color.alpha(color) / 255f
        var i = count * FLOATS
        val d = vertexData
        d[i++] = tx(x, y)
        d[i++] = ty(x, y)
        d[i++] = u
        d[i++] = v
        d[i++] = Color.red(color) / 255f * a     // 알파를 미리 곱한 색
        d[i++] = Color.green(color) / 255f * a
        d[i++] = Color.blue(color) / 255f * a
        d[i] = a
        count++
    }

    private fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, color: Int) {
        if (count + 3 > MAX_VERTS) flush()
        vertex(x1, y1, -1f, -1f, color)
        vertex(x2, y2, -1f, -1f, color)
        vertex(x3, y3, -1f, -1f, color)
    }

    private fun quad(l: Float, t: Float, r: Float, b: Float, u0: Float, v0: Float, u1: Float, v1: Float, color: Int) {
        if (count + 6 > MAX_VERTS) flush()
        vertex(l, t, u0, v0, color)
        vertex(r, t, u1, v0, color)
        vertex(l, b, u0, v1, color)
        vertex(r, t, u1, v0, color)
        vertex(r, b, u1, v1, color)
        vertex(l, b, u0, v1, color)
    }

    private fun dot(cx: Float, cy: Float, r: Float, color: Int) {
        val n = ellipsePoints(scratch2, cx, cy, r, r, 10, 0f, 360f)
        fan(cx, cy, scratch2, n - 1, true, color)
    }

    // 중심에서 점들로 삼각형 부채꼴 (closed면 마지막-첫 점도 연결)
    private fun fan(cx: Float, cy: Float, pts: FloatArray, n: Int, closed: Boolean, color: Int) {
        val last = if (closed) n else n - 1
        for (i in 0 until last) {
            val j = (i + 1) % n
            tri(cx, cy, pts[i * 2], pts[i * 2 + 1], pts[j * 2], pts[j * 2 + 1], color)
        }
    }

    // 바깥/안쪽 둘레 사이를 띠로 채운다. (테두리)
    private fun ring(outer: FloatArray, inner: FloatArray, n: Int, color: Int) {
        for (i in 0 until n) {
            val j = (i + 1) % n
            tri(outer[i * 2], outer[i * 2 + 1], outer[j * 2], outer[j * 2 + 1], inner[i * 2], inner[i * 2 + 1], color)
            tri(outer[j * 2], outer[j * 2 + 1], inner[j * 2], inner[j * 2 + 1], inner[i * 2], inner[i * 2 + 1], color)
        }
    }

    private fun quadPoints(o: FloatArray, l: Float, t: Float, r: Float, b: Float) {
        o[0] = l; o[1] = t; o[2] = r; o[3] = t; o[4] = r; o[5] = b; o[6] = l; o[7] = b
    }

    private fun segmentsFor(radius: Float) = (8 + sqrt(radius) * 3f).toInt().coerceIn(12, MAX_SEGMENTS)

    // 타원 위 점 seg+1개 (start부터 sweep도)
    private fun ellipsePoints(out: FloatArray, cx: Float, cy: Float, rx: Float, ry: Float,
                              seg: Int, start: Float, sweep: Float): Int {
        val s = start * PI.toFloat() / 180f
        val step = sweep * PI.toFloat() / 180f / seg
        for (i in 0..seg) {
            val a = s + step * i
            out[i * 2] = cx + cos(a) * rx
            out[i * 2 + 1] = cy + sin(a) * ry
        }
        return seg + 1
    }

    // 둥근 사각형 둘레 점
    private fun roundRectPoints(out: FloatArray, l: Float, t: Float, r: Float, b: Float, radius: Float): Int {
        val rad = max(0f, min(radius, min(r - l, b - t) / 2f))
        val centers = floatArrayOf(l + rad, t + rad, r - rad, t + rad, r - rad, b - rad, l + rad, b - rad)
        var n = 0
        for (c in 0 until 4) {
            val start = 180f + 90f * c
            for (k in 0..CORNER_SEGS) {
                val a = (start + 90f * k / CORNER_SEGS) * PI.toFloat() / 180f
                out[n * 2] = centers[c * 2] + cos(a) * rad
                out[n * 2 + 1] = centers[c * 2 + 1] + sin(a) * rad
                n++
            }
        }
        return n
    }

    // 쌓인 정점을 GPU로 그린다.
    private fun flush() {
        if (count == 0) return
        vertexBuffer.clear()
        vertexBuffer.put(vertexData, 0, count * FLOATS)
        vertexBuffer.position(0)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * FLOATS * 4, vertexBuffer)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, count)
        count = 0
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, v)
        GLES30.glAttachShader(program, f)
        GLES30.glLinkProgram(program)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "셰이더 연결 실패: " + GLES30.glGetProgramInfoLog(program) }
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "셰이더 컴파일 실패: " + GLES30.glGetShaderInfoLog(shader) }
        return shader
    }

    private companion object {
        const val FLOATS = 8              // 정점 하나: x, y, u, v, r, g, b, a
        const val MAX_VERTS = 12000
        const val MAX_SEGMENTS = 64
        const val CORNER_SEGS = 6
        const val MAX_TEXTS = 300

        // 정점 셰이더: 월드 좌표(0~1600, 0~800, 아래로 갈수록 y 증가)를 화면 좌표(-1~1)로 바꾼다.
        const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
layout(location = 2) in vec4 aColor;
uniform vec2 uView;
out vec2 vUv;
out vec4 vColor;
void main() {
    gl_Position = vec4(aPos.x / uView.x * 2.0 - 1.0, 1.0 - aPos.y / uView.y * 2.0, 0.0, 1.0);
    vUv = aUv;
    vColor = aColor;
}
"""

        // 조각 셰이더: u < 0 이면 색만 칠하고, 아니면 텍스처 색에 정점 색을 곱한다.
        const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
in vec2 vUv;
in vec4 vColor;
out vec4 fragColor;
void main() {
    vec4 base = vUv.x < -0.5 ? vec4(1.0) : texture(uTex, vUv);
    fragColor = base * vColor;
}
"""
    }
}

// 점을 이어 만드는 간단한 경로. (android.graphics.Path는 점을 꺼낼 수 없어서 대신 쓴다.)
// Gfx.path()가 채우기(FILL)는 다각형으로, 선(STROKE)은 꺾은선으로 그린다.
class GPath {
    var points = FloatArray(32)
        private set
    var count = 0
        private set

    fun reset() {
        count = 0
    }

    fun moveTo(x: Float, y: Float) {
        reset()
        lineTo(x, y)
    }

    fun lineTo(x: Float, y: Float) {
        if (count * 2 + 2 > points.size) points = points.copyOf(points.size * 2)
        points[count * 2] = x
        points[count * 2 + 1] = y
        count++
    }

    fun close() {}   // 채우기는 자동으로 닫힌다.
}
