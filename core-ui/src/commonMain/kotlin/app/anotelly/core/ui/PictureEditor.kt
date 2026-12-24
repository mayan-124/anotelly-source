package app.anotelly.core.ui

import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.*
import kotlinx.coroutines.*
import kotlin.math.*

class PictureSession(val editor: EditorState,val page: String,val element: PageElement,val mode: String)

internal fun EditorState.picture(): PageElement? {
    val s = liveSelection() ?: return null
    if (s.strokeIds.isNotEmpty() || s.splits.isNotEmpty()) return null
    return state.element(s.pageId,s.elementIds.singleOrNull() ?: return null)?.takeIf { it.type == ElementKind.Image }
}

internal fun EditorState.selectPicture(at: Placement): Boolean {
    val e = elements(at.id).lastOrNull {
        val x = at.x-it.centerX
        val y = at.y-it.centerY
        it.type == ElementKind.Image && abs(x*cos(it.rotation)+y*sin(it.rotation)) <= it.w/2 &&
            abs(y*cos(it.rotation)-x*sin(it.rotation)) <= it.h/2
    } ?: return false
    if (e.locked == true) searchApp?.capture?.edit = PictureSession(this,at.id,e,"Unlock")
    else selection = Selection(at.id,emptySet(),setOf(e.id))
    return true
}

fun EditorState.openPicture(mode: String) {
    val e = picture() ?: return
    searchApp?.capture?.edit = PictureSession(this,selection!!.pageId,e,mode)
}

internal fun EditorState.updatePicture(page: String,e: PageElement,img: PickedImage?,label: String) {
    val p = state.page(page) ?: return
    if (state.element(page,e.id) == null) return
    val ops = mutableListOf<Operation>()
    val result = if (img == null) e else {
        val asset = assetFor(img)
        if (!fits(page,listOf(asset),e.id)) return
        if (state.asset(asset.id) == null) ops += Operation.PutAsset(asset)
        val w = minOf(e.w,p.width,p.height*img.width/img.height)
        val h = minOf(p.height,w*img.height/img.width)
        e.copy(assetId=asset.id,w=w,h=h,x=(e.centerX-w/2).coerceIn(0f,p.width-w),y=(e.centerY-h/2).coerceIn(0f,p.height-h))
    }
    ops += Operation.PutElement(page,result)
    perform(ops,HistoryKind.Style,label)
    if (result.locked == true) selection = null
}

@Composable
internal fun PictureBar(editor: EditorState, modifier: Modifier = Modifier,more: (() -> Unit)? = null) {
    @Suppress("UNUSED_EXPRESSION") editor.version
    val e = editor.picture() ?: return
    val page = editor.selection!!.pageId
    val asset = e.assetId?.let(editor.state::asset) ?: return
    Row(modifier.widthIn(max=620.dp).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
        TextButton({ editor.openPicture("Crop") }) { Text("Crop") }
        TextButton({ editor.openPicture("Adjust") }) { Text("Adjust") }
        TextButton({ editor.imagePicker?.invoke { img ->
            editor.updatePicture(page,e.copy(sourceAssetId=null,edit=null),img,"Replace picture")
        } }) { Text("Replace") }
        TextButton({ editor.searchApp?.capture?.copyImage?.invoke(asset) }) { Text("Copy image") }
        TextButton({ editor.updatePicture(page,e.copy(locked=true),null,"Lock picture") }) { Text("Lock") }
        TextButton({ editor.openPicture("Paper") }) { Text("Set as paper") }
        TextButton({ editor.openPicture("Description") }) { Text("Description") }
        TextButton({ editor.deleteSelection() }) { Text("Delete",color=MaterialTheme.colorScheme.error) }
        if (more != null) TextButton(more) { Text("More") }
        Text("${asset.bytes.size/1024} KiB stored · ${pictureBytes(asset.bytes)/1024} KiB decoded · ${editor.pictureUsage(page)/1024} / 65536 KiB on page",
            Modifier.padding(horizontal=12.dp),style=MaterialTheme.typography.labelSmall)
    }
}

internal fun ImageBitmap.pixels() = Pixels(width,height,IntArray(width*height).also { readPixels(it) })

@Composable
internal fun PictureDialog(c: Capture,s: PictureSession) {
    val editor = s.editor
    val element = s.element
    val close = { c.edit = null }
    TrackOverlay(editor,close)
    val page = editor.state.page(s.page) ?: return
    if (s.mode == "Unlock" || s.mode == "Description") {
        var alt by remember(s) { mutableStateOf(element.alt.orEmpty()) }
        AlertDialog(onDismissRequest=close,title={ Text(s.mode) },text={
            if (s.mode == "Description") OutlinedTextField(alt,{ alt=it.take(1000) },label={ Text("Alternative text") })
            else Text("Unlock this picture to select and move it?")
        },confirmButton={ ConfirmButton({
            editor.updatePicture(s.page,if (s.mode=="Unlock") element.copy(locked=null) else element.copy(alt=alt.ifBlank { null }),null,s.mode)
            close()
        }) { Text("Done") } },dismissButton={ TextButton(close) { Text("Cancel") } })
        return
    }
    val paper = s.mode == "Paper"
    val original = editor.state.asset((if (paper) element.assetId else element.sourceAssetId ?: element.assetId) ?: return) ?: return
    val settings = c.app.settings.pictures
    var edit by remember(s) { mutableStateOf(if (paper) PictureEdit() else element.edit ?: PictureEdit()) }
    var mode by remember(s) { mutableStateOf(when {
        paper -> "Fit"
        s.mode == "Adjust" -> "Adjust"
        edit.outline.isNotEmpty() -> "Freeform"
        else -> "Rectangle"
    }) }
    var ratio by remember(s) { mutableStateOf(0f) }
    var handle by remember(s) { mutableIntStateOf(0) }
    var source by remember(s) { mutableStateOf<ImageBitmap?>(null) }
    var preview by remember(s) { mutableStateOf<ImageBitmap?>(null) }
    val show = mode in listOf("Adjust","Preview","Fit","Fill")
    val target = if (paper) page.width/page.height else null
    LaunchedEffect(s) {
        source = withContext(Dispatchers.Default) { decodeImage(original.bytes) }
        if (source == null) { c.app.message = "Could not read this picture"; close() }
    }
    if (source == null) {
        Dialog(close,properties=DialogProperties()) { CircularProgressIndicator() }
        return
    }
    val image = source ?: return
    val small by produceState<Pixels?>(null,image) {
        value = withContext(Dispatchers.Default) {
            val step = maxOf(1,maxOf(image.width,image.height)/900)
            val sw = image.width/step
            val sh = image.height/step
            if (step==1 || sw==0 || sh==0) image.pixels() else {
                val row = IntArray(image.width)
                val data = IntArray(sw*sh)
                for (y in 0 until sh) {
                    image.readPixels(row,startY=y*step,height=1)
                    for (x in 0 until sw) data[y*sw+x]=row[x*step]
                }
                Pixels(sw,sh,data)
            }
        }
    }
    LaunchedEffect(edit,mode,small) {
        val thumb=small ?: return@LaunchedEffect
        if (show) {
            delay(45)
            preview = withContext(Dispatchers.Default) {
                val result = thumb.render(edit,720,target,mode=="Fill")
                decodeImage(c.encode!!(result,settings,false).bytes)
            }
        }
    }
    fun save() {
        val changes = edit
        if (!changes.validQuad()) return
        close()
        c.run("Rendering picture") {
            val reset = !paper && changes == PictureEdit()
            val img = if (reset) PickedImage(original.bytes,original.mime,image.width,image.height) else withContext(Dispatchers.Default) {
                val pixels = image.pixels().render(changes,settings.side,target,mode=="Fill")
                encode!!(pixels,settings,original.mime=="image/jpeg" && pixels.data.all { it ushr 24 == 255 })
            }
            if (editor !== app.editor || editor.state.element(s.page,element.id) != element) return@run
            if (paper) {
                val asset = editor.assetFor(img)
                if (editor.fits(s.page,listOf(asset),element.id,true)) editor.perform(listOf(
                    Operation.PutAsset(asset), Operation.SetPageTemplate(s.page,Template.Custom,asset.id),
                    Operation.RemoveElement(s.page,element.id)), HistoryKind.Style,"Set picture as paper")
                editor.selection = null
            } else editor.updatePicture(s.page,element.copy(sourceAssetId=original.id.takeUnless { reset },
                edit=changes.takeUnless { reset }),img,"Edit picture")
        }
    }
    fun move(x: Float,y: Float) {
        edit = edit.dragHandle(handle,x,y,mode=="Corners",ratio)
    }
    val focus = remember { FocusRequester() }
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        Surface(Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val step = if (ev.isShiftPressed) 10f else 1f
            when(ev.key) {
                Key.Escape -> close()
                Key.Enter -> save()
                Key.DirectionLeft -> move(-step/image.width,0f)
                Key.DirectionRight -> move(step/image.width,0f)
                Key.DirectionUp -> move(0f,-step/image.height)
                Key.DirectionDown -> move(0f,step/image.height)
                else -> return@onPreviewKeyEvent false
            }
            true
        }.focusRequester(focus).focusable()) {
            Column(Modifier.safeDrawingPadding().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    TextButton(close) { Text("Cancel") }
                    TextButton({ edit=PictureEdit(); ratio=0f; mode=if (paper) "Fit" else "Rectangle" }) { Text("Reset") }
                    Button({ save() },enabled=edit.validQuad()) { Text("Done") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for (name in if (paper) listOf("Fit","Fill") else listOf("Rectangle","Freeform","Corners","Adjust","Preview")) {
                        FilterChip(mode==name,{
                            mode=name
                            if (name=="Rectangle") { ratio=0f; edit=edit.copy(outline=emptyList()).rectangle() }
                        },{ Text(name) })
                    }
                }
                Text(when(mode) {
                    "Corners" -> "Drag all four corners to the document edges. Preview shows the straightened page."
                    "Freeform" -> "Draw around the part to keep. Everything outside becomes transparent."
                    "Fit","Fill" -> "Fit keeps the whole picture. Fill trims the edges to cover the page."
                    "Adjust","Preview" -> "Done saves one edit. Reset restores the original."
                    else -> "Drag a corner or edge. Use Preview to check the result."
                },style=MaterialTheme.typography.bodySmall)
                val picturePadding = if (show || mode == "Freeform") 18.dp else 18.dp - CROP_HANDLE_RADIUS
                Box(Modifier.weight(1f).fillMaxWidth().padding(picturePadding),contentAlignment=Alignment.Center) {
                    if (show) preview?.let { Image(it,element.alt,Modifier.fillMaxSize()) } ?: CircularProgressIndicator()
                    else CropCanvas(image,edit,mode,handle,{ handle=it },{ edit=it },::move)
                }
                if (mode=="Rectangle") Row(Modifier.horizontalScroll(rememberScrollState())) {
                    val originalRatio = image.width.toFloat()/image.height
                    for ((label,r) in listOf("Free" to 0f,"Original" to originalRatio,"1:1" to 1f,"4:3" to 4f/3,"16:9" to 16f/9)) {
                        TextButton({
                            ratio=r/originalRatio
                            if (ratio>0) {
                                val dx=min(1f,ratio)/2
                                val dy=min(1f,1/ratio)/2
                                edit=edit.copy(corners=box(.5f-dx,.5f-dy,.5f+dx,.5f+dy))
                            }
                        }) { Text(label) }
                    }
                }
                if (mode=="Adjust") Column(Modifier.heightIn(max=215.dp).verticalScroll(rememberScrollState())) {
                    Row {
                        FilterChip(edit.grayscale,{ edit=edit.copy(grayscale=!edit.grayscale) },{ Text("Grayscale") })
                        TextButton({ edit=edit.copy(grayscale=true,brightness=.12f,contrast=1.85f) }) { Text("Document") }
                    }
                    Level("Brightness",edit.brightness,-.6f.. .6f) { edit=edit.copy(brightness=it) }
                    Level("Contrast",edit.contrast,0f..2f) { edit=edit.copy(contrast=it) }
                    Level("Opacity",edit.opacity,0f..1f) { edit=edit.copy(opacity=it) }
                }
                if (!paper) Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton({ edit=edit.copy(turns=(edit.turns+1)%4); mode="Preview" }) { Text("Turn 90°") }
                    Level("Straighten "+edit.degrees.roundToInt()+"°",edit.degrees,-15f..15f) {
                        edit=edit.copy(degrees=it); if (!show) mode="Preview"
                    }
                }
            }
        }
    }
}

@Composable
private fun Level(label: String,value: Float,range: ClosedFloatingPointRange<Float>,change: (Float)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,style=MaterialTheme.typography.labelMedium)
        Slider(value,change,Modifier.weight(1f),valueRange=range)
    }
}

private fun box(l: Float,t: Float,r: Float,b: Float) = listOf(l,t,r,t,r,b,l,b)

private fun PictureEdit.rectangle(): PictureEdit {
    val x = corners.filterIndexed { i,_ -> i%2==0 }
    val y = corners.filterIndexed { i,_ -> i%2==1 }
    return copy(corners=box(x.min(),y.min(),x.max(),y.max()))
}

internal fun PictureEdit.dragHandle(index: Int,dx: Float,dy: Float,perspective: Boolean,ratio: Float): PictureEdit {
    val q = corners.toMutableList()
    if (perspective) {
        val i = (index%4)*2
        q[i]=(q[i]+dx).coerceIn(0f,1f)
        q[i+1]=(q[i+1]+dy).coerceIn(0f,1f)
        return copy(corners=q).takeIf { it.validQuad() } ?: this
    }
    var l=q[0]; var t=q[1]; var r=q[4]; var b=q[5]
    val left = index==0 || index==3 || index==7
    val top = index==0 || index==1 || index==4
    if (left) l=(l+dx).coerceIn(0f,r)
    else if (index!=4 && index!=6) r=(r+dx).coerceIn(l,1f)
    if (top) t=(t+dy).coerceIn(0f,b)
    else if (index!=5 && index!=7) b=(b+dy).coerceIn(t,1f)
    if (ratio>0) {
        val width = if (index==4 || index==6 || (index<4 && abs(dy)>abs(dx))) (b-t)*ratio else r-l
        val w=minOf(width,if (left) r else 1-l,(if (top) b else 1-t)*ratio)
        if (left) l=r-w else r=l+w
        if (top) t=b-w/ratio else b=t+w/ratio
    }
    return copy(corners=box(l,t,r,b)).takeIf { it.validQuad() && r-l>.005f && b-t>.005f } ?: this
}

private val CROP_HANDLE_RADIUS = 10.dp
/** How far from a handle a press outside the picture still grabs it: a fingertip, not the drawn dot. */
private val CROP_GRAB_RADIUS = 24.dp

/** Fit the same image inside its original margins; for handle modes the outer radius now receives input too. */
private fun cropImageArea(canvas: IntSize, aspect: Float, margin: Int, free: Boolean): IntRect {
    if (free) return IntRect(0, 0, canvas.width, canvas.height)
    val maxW = (canvas.width - 2 * margin).coerceAtLeast(1)
    val maxH = (canvas.height - 2 * margin).coerceAtLeast(1)
    val w = minOf(maxW, (maxH * aspect).roundToInt()).coerceAtLeast(1)
    val h = minOf(maxH, (maxW / aspect).roundToInt()).coerceAtLeast(1)
    val left = (canvas.width - w) / 2
    val top = (canvas.height - h) / 2
    return IntRect(left, top, left + w, top + h)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CropCanvas(image: ImageBitmap,edit: PictureEdit,mode: String,handle: Int,select: (Int)->Unit,
                       update: (PictureEdit)->Unit,move: (Float,Float)->Unit) {
    val latest by rememberUpdatedState(edit)
    val drag by rememberUpdatedState(move)
    val free = mode=="Freeform"
    val aspect = image.width.toFloat() / image.height
    fun pointInImage(p: List<Float>, area: IntRect) = Offset(area.left + p[0] * area.width, area.top + p[1] * area.height)
    fun handles(area: IntRect): List<Offset> {
        val p = latest.corners.chunked(2).map { pointInImage(it, area) }
        return if (mode=="Rectangle") p+p.indices.map { (p[it]+p[(it+1)%4])/2f } else p
    }
    val color = MaterialTheme.colorScheme.primary
    val surface = if (free) Modifier.aspectRatio(aspect) else Modifier.fillMaxSize()
    Canvas(surface.pointerInput(mode,image) {
        val area = cropImageArea(size, aspect, CROP_HANDLE_RADIUS.roundToPx(), free)
        val w = area.width.toFloat()
        val h = area.height.toFloat()
        if (w <= 0f || h <= 0f) return@pointerInput
        fun point(p: Offset) = listOf(((p.x-area.left)/w).coerceIn(0f,1f),((p.y-area.top)/h).coerceIn(0f,1f))
        var active=false
        detectDragGestures(orientationLock=null, onDragStart={ down, slop, _ ->
            val p = slop.position
            if (free) {
                active = true
                update(latest.copy(outline=point(p)))
            } else {
                val start = down.position
                val inside = start.x >= area.left && start.x < area.right && start.y >= area.top && start.y < area.bottom
                // In the original image area keep existing behavior; outside, only a press near a knob can start a crop.
                val hit = if (inside) p else start
                val points = handles(area)
                val i = points.indices.minBy { (points[it]-hit).getDistance() }
                val distance = (points[i]-hit).getDistance()
                active = if (inside) distance < 38.dp.toPx() else distance <= CROP_GRAB_RADIUS.toPx()
                if (inside || active) select(i)
            }
        },onDrag={ change,delta ->
            if (active) {
                change.consume()
                if (!free) drag(delta.x/w,delta.y/h)
                else if (latest.outline.size<8192) update(latest.copy(outline=latest.outline+point(change.position)))
            }
        })
    }) {
        val area = cropImageArea(IntSize(size.width.roundToInt(),size.height.roundToInt()), aspect, CROP_HANDLE_RADIUS.roundToPx(), free)
        if (area.width <= 0 || area.height <= 0) return@Canvas
        drawImage(image,dstOffset=IntOffset(area.left,area.top),dstSize=IntSize(area.width,area.height))
        val points=if (free) edit.outline.chunked(2).map { pointInImage(it, area) } else handles(area)
        val n=if (free) points.size else 4
        for (i in 0 until n) {
            val next=points[(i+1)%n]
            drawLine(Color.Black,points[i],next,4.dp.toPx())
            drawLine(Color.White,points[i],next,2.dp.toPx())
        }
        if (!free) points.forEachIndexed { i,p ->
            drawCircle(Color.White,CROP_HANDLE_RADIUS.toPx(),p)
            drawCircle(if (i==handle) color else Color.DarkGray,7.dp.toPx(),p)
        }
    }
}
