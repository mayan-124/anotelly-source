package app.anotelly.core.model

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

object TestData {
    fun stroke(random: Random, points: Int = 120, brushId: String = BrushIds.PEN): Stroke {
        val b = StrokePoints.Builder(points)
        var x = random.nextFloat() * 500f
        var y = random.nextFloat() * 800f
        var t = 0
        for (i in 0 until points) {
            val a = random.nextFloat() * 6.28f
            x += cos(a) * 2.5f
            y += sin(a) * 2.5f
            t += 4 + random.nextInt(4)
            b.add(x, y, random.nextFloat(), random.nextFloat() * 1.2f, random.nextFloat() * 6.2f - 3.1f, t)
        }
        return Stroke(newId(random), BrushSpec(brushId, 0xFF112233.toInt(), 1.5f + random.nextFloat()), b.build())
    }

    fun meta(id: String = "nb1") = NotebookMeta(
        id = id,
        title = "Test notebook",
        createdAt = 1_700_000_000_000,
        modifiedAt = 1_700_000_000_000,
        pageSize = PageSize.A4,
        defaultTemplate = Template.Lined,
    )
}
