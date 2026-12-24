package app.anotelly.core.ui

import app.anotelly.core.model.PictureEdit
import kotlin.math.*
import kotlinx.coroutines.*

class Pixels(val width: Int,val height: Int,val data: IntArray)

internal fun PictureEdit.validQuad(): Boolean {
    val q = corners
    if (q.size != 8 || q.any { it !in 0f..1f }) return false
    return (0..6 step 2).all { i ->
        val j = (i+2)%8
        val k = (i+4)%8
        (q[j]-q[i])*(q[k+1]-q[j+1]) - (q[j+1]-q[i+1])*(q[k]-q[j]) > .00001f
    }
}

/** Inverse projective mapping from the destination unit square, then bilinear sampling.
 * All edits use the original pixels, including after a save and reopen. */
suspend fun Pixels.render(edit: PictureEdit, limit: Int, paper: Float? = null, fill: Boolean = false): Pixels {
    require(edit.validQuad() && limit in 1..4096)
    val q = edit.corners
    fun distance(i: Int,j: Int) = hypot((q[i]-q[j])*width,(q[i+1]-q[j+1])*height)
    val cw = max(1f,max(distance(0,2),distance(4,6)))
    val ch = max(1f,max(distance(2,4),distance(6,0)))
    val swap = edit.turns%2 != 0
    val aspect = if (swap) ch/cw else cw/ch
    val ratio = paper ?: aspect
    val side = if (paper != null) limit.toFloat() else min(limit.toFloat(),max(cw,ch))
    val w = max(1,(side*min(1f,ratio)).roundToInt())
    val h = max(1,(side*min(1f,1/ratio)).roundToInt())
    val out = IntArray(w*h)
    val dx = q[2]-q[4]
    val dy = q[3]-q[5]
    val ex = q[6]-q[4]
    val ey = q[7]-q[5]
    val sx = q[0]-q[2]+q[4]-q[6]
    val sy = q[1]-q[3]+q[5]-q[7]
    val det = dx*ey-ex*dy
    val g = (sx*ey-ex*sy)/det
    val k = (dx*sy-sx*dy)/det
    val a = q[2]*(1+g)-q[0]
    val b = q[6]*(1+k)-q[0]
    val d = q[3]*(1+g)-q[1]
    val e = q[7]*(1+k)-q[1]
    val angle = (edit.turns*90+edit.degrees)*PI/180
    val cs = cos(angle).toFloat()
    val sn = sin(angle).toFloat()
    val scale = if (fill) max(w/(if (swap) ch else cw),h/(if (swap) cw else ch)) else min(w/(if (swap) ch else cw),h/(if (swap) cw else ch))
    val mask = if (edit.outline.size >= 6) outlineMask(edit.outline) else null
    val job = currentCoroutineContext()
    for (y in 0 until h) {
        job.ensureActive()
        for (x in 0 until w) {
            val xx = (x+.5f-w*.5f)/scale
            val yy = (y+.5f-h*.5f)/scale
            val u = (xx*cs+yy*sn)/cw+.5f
            val v = (yy*cs-xx*sn)/ch+.5f
            if (u !in 0f..1f || v !in 0f..1f) continue
            val denom = g*u+k*v+1
            val px = (((a*u+b*v+q[0])/denom)*width-.5f).coerceIn(0f,width-1f)
            val py = (((d*u+e*v+q[1])/denom)*height-.5f).coerceIn(0f,height-1f)
            val left = px.toInt()
            val top = py.toInt()
            if (mask != null && !mask[py.roundToInt()*width+px.roundToInt()]) continue
            val right = min(width-1,left+1)
            val bottom = min(height-1,top+1)
            val fx = px-left
            val fy = py-top
            val tl = data[top*width+left]
            val tr = data[top*width+right]
            val bl = data[bottom*width+left]
            val br = data[bottom*width+right]
            fun channel(shift: Int): Float {
                val t = (tl ushr shift and 255)*(1-fx)+(tr ushr shift and 255)*fx
                val bot = (bl ushr shift and 255)*(1-fx)+(br ushr shift and 255)*fx
                return t*(1-fy)+bot*fy
            }
            val r = channel(16)
            val green = channel(8)
            val blue = channel(0)
            val gray = r*.2126f+green*.7152f+blue*.0722f
            fun adjust(c: Float) = (((if (edit.grayscale) gray else c)-127.5f)*edit.contrast+127.5f+edit.brightness*255).roundToInt().coerceIn(0,255)
            out[y*w+x] = ((channel(24)*edit.opacity).roundToInt() shl 24) or (adjust(r) shl 16) or (adjust(green) shl 8) or adjust(blue)
        }
    }
    return Pixels(w,h,out)
}

/** Even-odd fill, one scan line at a time so concave outlines keep their holes. */
private fun Pixels.outlineMask(points: List<Float>): BooleanArray {
    require(points.size%2 == 0 && points.size <= 8192)
    val keep = BooleanArray(width*height)
    val crossings = ArrayList<Int>()
    for (y in 0 until height) {
        val v = (y+.5f)/height
        crossings.clear()
        var j = points.size-2
        for (i in points.indices step 2) {
            val y0 = points[j+1]
            val y1 = points[i+1]
            if ((y0 > v) != (y1 > v)) {
                val x = points[j]+(points[i]-points[j])*(v-y0)/(y1-y0)
                crossings += (x*width).roundToInt().coerceIn(0,width)
            }
            j = i
        }
        crossings.sort()
        for (i in 1 until crossings.size step 2) keep.fill(true,y*width+crossings[i-1],y*width+crossings[i])
    }
    return keep
}
