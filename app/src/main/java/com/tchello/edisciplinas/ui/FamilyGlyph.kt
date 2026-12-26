// Tchello Icons 0.1.1 · family profile · Material Symbols (Apache 2.0) and original artwork.
// Catalog SHA-256: 487278ff0a44a9c00603eebe2cae301ef446b04bc032f35c7f49e2ba1a621ee7
// Keep the original path at rest. The caller owns time, selection, press and reduced motion.
package com.tchello.edisciplinas.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

internal class FamilyGlyph(val slot: Int) {
    val durationMs: Int get() = durationMs(slot)
    private val layers = geometry(slot)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun draw(canvas: Canvas, sizePx: Float, color: Int, progress: Float, rtl: Boolean = false) {
        if (sizePx <= 0f) return
        val t = if (progress > 0f && progress < 1f) progress else 0f
        val save = canvas.save()
        try {
            val scale = sizePx / 24f
            canvas.scale(scale, scale)
            if (rtl && mirrors(slot)) canvas.scale(-1f, 1f, 12f, 12f)
            paint.color = color
            for (layer in layers) {
                val angles = layer.angles
                if (angles != null && t != 0f) canvas.rotate(sample(angles, t), 12f, 12f)
                paint.style = if (layer.width == 0f) Paint.Style.FILL else Paint.Style.STROKE
                paint.strokeWidth = layer.width
                paint.strokeCap = layer.cap
                paint.strokeJoin = Paint.Join.ROUND
                layer.trace(path, t)
                canvas.drawPath(path, paint)
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    // One track per distinct coordinate curve. Interpolate in place, with no parsing during draw.
    private class Layer(
        val width: Float, val cap: Paint.Cap, val angles: FloatArray?,
        private val ops: String, private val indices: IntArray, private val tracks: Array<FloatArray>
    ) {
        private val values = FloatArray(tracks.size)
        fun trace(path: Path, t: Float) {
            for (i in tracks.indices) values[i] = sample(tracks[i], t)
            path.rewind()
            var j = 0
            for (op in ops) {
                when (op) {
                    'M' -> path.moveTo(values[indices[j++]], values[indices[j++]])
                    'L' -> path.lineTo(values[indices[j++]], values[indices[j++]])
                    'Q' -> path.quadTo(values[indices[j++]], values[indices[j++]],
                        values[indices[j++]], values[indices[j++]])
                    'C' -> path.cubicTo(values[indices[j++]], values[indices[j++]],
                        values[indices[j++]], values[indices[j++]], values[indices[j++]], values[indices[j++]])
                    'Z' -> path.close()
                }
            }
        }
    }

    companion object {
        private fun sample(track: FloatArray, t: Float): Float {
            if (track.size == 1 || t == 0f) return track[0]
            val frame = t * track.lastIndex
            val i = frame.toInt().coerceAtMost(track.lastIndex - 1)
            return track[i] + (track[i + 1] - track[i]) * (frame - i)
        }

        fun durationMs(slot: Int): Int = when (slot) {
            0 -> 520 // campus_md_today
            1 -> 630 // campus_md_school
            2 -> 590 // campus_md_library_books
            3 -> 470 // campus_md_settings
            else -> error("Unknown dock slot: $slot")
        }

        private fun geometry(slot: Int): Array<Layer> = when (slot) {
            0 -> arrayOf(layerCampusMdToday0())
            1 -> arrayOf(layerCampusMdSchool0())
            2 -> arrayOf(layerCampusMdLibraryBooks0())
            3 -> arrayOf(layerCampusMdSettings0())
            else -> error("Unknown dock slot: $slot")
        }

        private fun mirrors(slot: Int) = slot == 2

        private fun layerCampusMdToday0() = Layer(
            0f, Paint.Cap.BUTT, null,
            "MLLCCLLLCCLLCLCLCLCZMLCLLLCZMLCLCLCLCZ",
            intArrayOf(0, 1, 2, 1, 2, 3, 2, 4, 5, 6, 7, 6, 8, 6, 9, 4, 9, 3, 9, 1, 10, 1, 10, 3, 10, 4, 11, 6, 12, 6, 13, 6, 14, 4, 14, 3, 14, 1, 15, 1, 16, 1, 17, 18, 17, 15, 1, 0, 1, 19, 16, 20, 15, 20, 0, 20, 19, 20, 20, 19, 20, 0, 20, 15, 20, 18, 19, 1, 0, 1, 2, 0, 14, 0, 21, 0, 15, 22, 15, 2, 15, 10, 0, 10, 0, 2, 0, 22, 22, 0, 2, 0, 23, 24, 25, 24, 26, 24, 27, 28, 27, 29, 27, 30, 27, 31, 26, 32, 25, 32, 23, 32, 33, 32, 34, 31, 34, 30, 34, 29, 34, 28, 33, 24, 23, 24),
            layerCampusMdToday0Part0() +
                layerCampusMdToday0Part1()
        )

        private fun layerCampusMdToday0Part0() = arrayOf(
            floatArrayOf(19f),
            floatArrayOf(3f),
            floatArrayOf(18f),
            floatArrayOf(2f),
            floatArrayOf(1.45f),
            floatArrayOf(17.55f),
            floatArrayOf(1f),
            floatArrayOf(17f),
            floatArrayOf(16.45f),
            floatArrayOf(16f),
            floatArrayOf(8f),
            floatArrayOf(7.55f),
            floatArrayOf(7f),
            floatArrayOf(6.45f),
            floatArrayOf(6f),
            floatArrayOf(5f),
            floatArrayOf(3.89f),
            floatArrayOf(3.01f),
            floatArrayOf(3.9f),
            floatArrayOf(20.1f),
            floatArrayOf(21f),
            floatArrayOf(5.45f),
            floatArrayOf(18.55f),
            floatArrayOf(8f, 8.3281f, 9.1597f, 10.2659f, 11.418f, 12.3869f, 12.9438f, 12.9974f, 12.7923f, 12.3151f, 11.6448f, 10.8607f, 10.0418f, 9.2672f, 8.6159f, 8.1672f, 8f),
            floatArrayOf(10f, 9.767f, 9.3231f, 9.0583f, 9.1781f, 9.5912f, 9.9578f, 9.998f, 9.8487f, 9.5508f, 9.2492f, 9.0698f, 9.0819f, 9.281f, 9.5896f, 9.8772f, 10f),
            floatArrayOf(11f, 11.3281f, 12.1597f, 13.2659f, 14.418f, 15.3869f, 15.9438f, 15.9974f, 15.7923f, 15.3151f, 14.6448f, 13.8607f, 13.0418f, 12.2672f, 11.6159f, 11.1672f, 11f),
            floatArrayOf(11.55f, 11.8781f, 12.7097f, 13.8159f, 14.968f, 15.9369f, 16.4938f, 16.5474f, 16.3423f, 15.8651f, 15.1948f, 14.4107f, 13.5918f, 12.8172f, 12.1659f, 11.7172f, 11.55f),
            floatArrayOf(12f, 12.3281f, 13.1597f, 14.2659f, 15.418f, 16.3869f, 16.9438f, 16.9974f, 16.7923f, 16.3151f, 15.6448f, 14.8607f, 14.0418f, 13.2672f, 12.6159f, 12.1672f, 12f),
            floatArrayOf(10.45f, 10.217f, 9.7731f, 9.5083f, 9.6281f, 10.0412f, 10.4078f, 10.448f, 10.2987f, 10.0008f, 9.6992f, 9.5198f, 9.5319f, 9.731f, 10.0396f, 10.3272f, 10.45f),
            floatArrayOf(11f, 10.767f, 10.3231f, 10.0583f, 10.1781f, 10.5912f, 10.9578f, 10.998f, 10.8487f, 10.5508f, 10.2492f, 10.0698f, 10.0819f, 10.281f, 10.5896f, 10.8772f, 11f),
            floatArrayOf(14f, 13.767f, 13.3231f, 13.0583f, 13.1781f, 13.5912f, 13.9578f, 13.998f, 13.8487f, 13.5508f, 13.2492f, 13.0698f, 13.0819f, 13.281f, 13.5896f, 13.8772f, 14f),
            floatArrayOf(14.55f, 14.317f, 13.8731f, 13.6083f, 13.7281f, 14.1412f, 14.5078f, 14.548f, 14.3987f, 14.1008f, 13.7992f, 13.6198f, 13.6319f, 13.831f, 14.1396f, 14.4272f, 14.55f)
        )

        private fun layerCampusMdToday0Part1() = arrayOf(
            floatArrayOf(15f, 14.767f, 14.3231f, 14.0583f, 14.1781f, 14.5912f, 14.9578f, 14.998f, 14.8487f, 14.5508f, 14.2492f, 14.0698f, 14.0819f, 14.281f, 14.5896f, 14.8772f, 15f),
            floatArrayOf(7.45f, 7.7781f, 8.6097f, 9.7159f, 10.868f, 11.8369f, 12.3938f, 12.4474f, 12.2423f, 11.7651f, 11.0948f, 10.3107f, 9.4918f, 8.7172f, 8.0659f, 7.6172f, 7.45f),
            floatArrayOf(7f, 7.3281f, 8.1597f, 9.2659f, 10.418f, 11.3869f, 11.9438f, 11.9974f, 11.7923f, 11.3151f, 10.6448f, 9.8607f, 9.0418f, 8.2672f, 7.6159f, 7.1672f, 7f)
        )

        private fun layerCampusMdSchool0() = Layer(
            0f, Paint.Cap.BUTT, null,
            "MLCLCLCLLCLZMLCLCLLCCLCLCLZ",
            intArrayOf(0, 1, 0, 2, 0, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 11, 13, 9, 14, 7, 15, 5, 16, 3, 16, 2, 16, 1, 13, 17, 12, 18, 10, 18, 8, 17, 0, 1, 8, 19, 20, 21, 22, 23, 22, 24, 20, 25, 8, 26, 10, 27, 12, 27, 13, 26, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 44, 46, 47, 48, 49, 50, 13, 19, 12, 51, 10, 51, 8, 19, 8, 19),
            layerCampusMdSchool0Part0() +
                layerCampusMdSchool0Part1()
        )

        private fun layerCampusMdSchool0Part0() = arrayOf(
            floatArrayOf(5f),
            floatArrayOf(13.18f),
            floatArrayOf(15.99f),
            floatArrayOf(16.72f),
            floatArrayOf(5.4f),
            floatArrayOf(17.4f),
            floatArrayOf(6.04f),
            floatArrayOf(17.75f),
            floatArrayOf(11.04f),
            floatArrayOf(20.48f),
            floatArrayOf(11.64f),
            floatArrayOf(20.81f),
            floatArrayOf(12.36f),
            floatArrayOf(12.96f),
            floatArrayOf(17.96f),
            floatArrayOf(18.6f),
            floatArrayOf(19f),
            floatArrayOf(16.48f),
            floatArrayOf(16.81f),
            floatArrayOf(3.52f),
            floatArrayOf(2.61f),
            floatArrayOf(8.12f),
            floatArrayOf(1.92f),
            floatArrayOf(8.5f),
            floatArrayOf(9.5f),
            floatArrayOf(9.88f),
            floatArrayOf(14.48f),
            floatArrayOf(14.81f),
            floatArrayOf(21f),
            floatArrayOf(10.09f),
            floatArrayOf(21f, 22.4768f, 23.2167f, 23.1148f, 22.3599f, 21.3286f, 20.4462f, 19.9783f, 19.9645f, 20.2851f, 20.7345f, 21.1045f, 21.2746f, 21.2509f, 21.1311f, 21.0288f, 21f),
            floatArrayOf(16f, 16.065f, 15.9592f, 15.9794f, 16.0732f, 16.0463f, 15.8791f, 15.7328f, 15.7278f, 15.8334f, 15.9489f, 16.0167f, 16.0399f, 16.037f, 16.0207f, 16.0048f, 16f)
        )

        private fun layerCampusMdSchool0Part1() = arrayOf(
            floatArrayOf(21f, 22.6114f, 23.4166f, 23.3058f, 22.4841f, 21.3591f, 20.3943f, 19.8817f, 19.8666f, 20.2178f, 20.7097f, 21.1142f, 21.3f, 21.2741f, 21.1433f, 21.0315f, 21f),
            floatArrayOf(16.55f, 16.5983f, 16.4716f, 16.4952f, 16.609f, 16.5954f, 16.4267f, 16.2742f, 16.269f, 16.3793f, 16.4983f, 16.5666f, 16.5894f, 16.5865f, 16.5706f, 16.5548f, 16.55f),
            floatArrayOf(21.45f, 23.1579f, 23.9994f, 23.8841f, 23.024f, 21.8333f, 20.7997f, 20.2458f, 20.2294f, 20.6094f, 21.139f, 21.5721f, 21.7704f, 21.7428f, 21.6031f, 21.4837f, 21.45f),
            floatArrayOf(17f, 16.9245f, 16.7273f, 16.7609f, 16.9458f, 17.0198f, 16.9171f, 16.7962f, 16.7919f, 16.8809f, 16.9682f, 17.0086f, 17.018f, 17.0171f, 17.0105f, 17.0026f, 17f),
            floatArrayOf(22f, 23.6911f, 24.5117f, 24.3999f, 23.5598f, 22.3824f, 21.3473f, 20.7872f, 20.7706f, 21.1553f, 21.6884f, 22.122f, 22.3198f, 22.2923f, 22.153f, 22.0337f, 22f),
            floatArrayOf(17f, 16.7899f, 16.5273f, 16.5699f, 16.8216f, 16.9894f, 16.9691f, 16.8927f, 16.8898f, 16.9482f, 16.993f, 16.9989f, 16.9926f, 16.9938f, 16.9983f, 16.9999f, 17f),
            floatArrayOf(22.55f, 24.2244f, 25.0241f, 24.9156f, 24.0956f, 22.9316f, 21.8948f, 21.3287f, 21.3118f, 21.7012f, 22.2379f, 22.6719f, 22.8692f, 22.8418f, 22.7028f, 22.5837f, 22.55f),
            floatArrayOf(17f, 16.6553f, 16.3274f, 16.3789f, 16.6975f, 16.959f, 17.0211f, 16.9893f, 16.9876f, 17.0154f, 17.0178f, 16.9892f, 16.9671f, 16.9706f, 16.9861f, 16.9972f, 17f),
            floatArrayOf(23f, 24.5506f, 25.2798f, 25.1813f, 24.4324f, 23.356f, 22.3853f, 21.8507f, 21.8347f, 22.2028f, 22.7077f, 23.1139f, 23.2979f, 23.2724f, 23.1428f, 23.0315f, 23f),
            floatArrayOf(16.55f, 16.1088f, 15.7446f, 15.8006f, 16.1575f, 16.4848f, 16.6156f, 16.6252f, 16.6249f, 16.6238f, 16.5885f, 16.5313f, 16.4968f, 16.5019f, 16.5263f, 16.5451f, 16.55f),
            floatArrayOf(23f, 24.416f, 25.0799f, 24.9903f, 24.3083f, 23.3256f, 22.4373f, 21.9472f, 21.9325f, 22.2701f, 22.7325f, 23.1042f, 23.2724f, 23.2491f, 23.1306f, 23.0288f, 23f),
            floatArrayOf(16f, 15.5755f, 15.2322f, 15.2848f, 15.6217f, 15.9356f, 16.068f, 16.0838f, 16.0836f, 16.0779f, 16.0391f, 15.9814f, 15.9474f, 15.9524f, 15.9764f, 15.9951f, 16f),
            floatArrayOf(23f),
            floatArrayOf(9.59f),
            floatArrayOf(9.22f),
            floatArrayOf(22.8f),
            floatArrayOf(8.89f),
            floatArrayOf(22.48f),
            floatArrayOf(8.71f),
            floatArrayOf(3.2f)
        )

        private fun layerCampusMdLibraryBooks0() = Layer(
            0f, Paint.Cap.BUTT, null,
            "MCLCLCCLCLCZMLCLCLCLCZMLCCLCCZMLCCLCCZMLCCLCCZ",
            intArrayOf(0, 1, 2, 1, 3, 4, 3, 5, 3, 6, 3, 7, 8, 9, 10, 9, 11, 9, 12, 9, 13, 14, 13, 15, 13, 16, 12, 6, 11, 6, 17, 6, 18, 6, 10, 19, 10, 20, 10, 5, 10, 4, 21, 1, 0, 1, 6, 3, 22, 3, 23, 3, 1, 8, 1, 10, 1, 24, 1, 25, 23, 13, 22, 13, 6, 13, 7, 13, 9, 25, 9, 24, 9, 10, 9, 8, 7, 3, 6, 3, 26, 27, 28, 27, 29, 27, 30, 31, 30, 32, 30, 33, 29, 30, 28, 30, 26, 30, 34, 30, 35, 33, 35, 32, 35, 31, 34, 27, 26, 27, 36, 37, 38, 37, 39, 37, 30, 40, 30, 41, 30, 42, 39, 43, 38, 43, 36, 43, 44, 43, 45, 42, 45, 41, 45, 40, 44, 37, 36, 37, 46, 5, 47, 5, 48, 5, 30, 49, 30, 1, 30, 50, 48, 17, 47, 17, 46, 17, 51, 17, 52, 50, 52, 1, 52, 49, 51, 5, 46, 5),
            layerCampusMdLibraryBooks0Part0() +
                layerCampusMdLibraryBooks0Part1()
        )

        private fun layerCampusMdLibraryBooks0Part0() = arrayOf(
            floatArrayOf(3f),
            floatArrayOf(6f),
            floatArrayOf(2.45f),
            floatArrayOf(2f),
            floatArrayOf(6.45f),
            floatArrayOf(7f),
            floatArrayOf(20f),
            floatArrayOf(21.1f),
            floatArrayOf(2.9f),
            floatArrayOf(22f),
            floatArrayOf(4f),
            floatArrayOf(17f),
            floatArrayOf(17.55f),
            floatArrayOf(18f),
            floatArrayOf(21.55f),
            floatArrayOf(21f),
            floatArrayOf(20.45f),
            floatArrayOf(5f),
            floatArrayOf(4.45f),
            floatArrayOf(19.55f),
            floatArrayOf(19f),
            floatArrayOf(3.55f),
            floatArrayOf(8f),
            floatArrayOf(6.9f),
            floatArrayOf(16f),
            floatArrayOf(17.1f),
            floatArrayOf(18f, 18f, 17.9626f, 16.3592f, 13.4309f, 10.6178f, 9.36f, 9.4175f, 10.1056f, 11.3787f, 12.9932f, 14.7053f, 16.271f, 17.4467f, 17.9884f, 18f, 18f),
            floatArrayOf(11f),
            floatArrayOf(10f, 10f, 9.9958f, 9.8177f, 9.4923f, 9.1798f, 9.04f, 9.0464f, 9.1228f, 9.2643f, 9.4437f, 9.6339f, 9.8079f, 9.9385f, 9.9987f, 10f, 10f),
            floatArrayOf(9.45f, 9.45f, 9.4481f, 9.368f, 9.2215f, 9.0809f, 9.018f, 9.0209f, 9.0553f, 9.1189f, 9.1997f, 9.2853f, 9.3636f, 9.4223f, 9.4494f, 9.45f, 9.45f),
            floatArrayOf(9f),
            floatArrayOf(10.55f)
        )

        private fun layerCampusMdLibraryBooks0Part1() = arrayOf(
            floatArrayOf(10f),
            floatArrayOf(9.45f),
            floatArrayOf(18.55f, 18.55f, 18.5104f, 16.809f, 13.7017f, 10.7166f, 9.382f, 9.443f, 10.1731f, 11.5241f, 13.2373f, 15.0539f, 16.7153f, 17.9629f, 18.5377f, 18.55f, 18.55f),
            floatArrayOf(19f, 19f, 18.9585f, 17.1769f, 13.9232f, 10.7975f, 9.4f, 9.4639f, 10.2284f, 11.643f, 13.4369f, 15.3392f, 17.0789f, 18.3852f, 18.9871f, 19f, 19f),
            floatArrayOf(14f, 14f, 14f, 14f, 13.9192f, 12.8568f, 11.1865f, 9.7081f, 9.2f, 9.2657f, 9.709f, 10.4558f, 11.3705f, 12.3177f, 13.162f, 13.7679f, 14f),
            floatArrayOf(15f),
            floatArrayOf(10f, 10f, 10f, 10f, 9.9838f, 9.7714f, 9.4373f, 9.1416f, 9.04f, 9.0531f, 9.1418f, 9.2912f, 9.4741f, 9.6635f, 9.8324f, 9.9536f, 10f),
            floatArrayOf(9.45f, 9.45f, 9.45f, 9.45f, 9.4427f, 9.3471f, 9.1968f, 9.0637f, 9.018f, 9.0239f, 9.0638f, 9.131f, 9.2133f, 9.2986f, 9.3746f, 9.4291f, 9.45f),
            floatArrayOf(14.55f),
            floatArrayOf(14f),
            floatArrayOf(13.45f),
            floatArrayOf(13f),
            floatArrayOf(14.55f, 14.55f, 14.55f, 14.55f, 14.4603f, 13.2811f, 11.427f, 9.786f, 9.222f, 9.2949f, 9.787f, 10.6159f, 11.6313f, 12.6827f, 13.6199f, 14.2924f, 14.55f),
            floatArrayOf(15f, 15f, 15f, 15f, 14.903f, 13.6282f, 11.6238f, 9.8497f, 9.24f, 9.3188f, 9.8509f, 10.747f, 11.8446f, 12.9813f, 13.9944f, 14.7215f, 15f),
            floatArrayOf(18f, 16.7422f, 13.9291f, 11.0008f, 9.3974f, 9.378f, 9.9498f, 11.1458f, 12.722f, 14.4348f, 16.0404f, 17.2948f, 17.9544f, 18f, 18f, 18f, 18f),
            floatArrayOf(10f, 9.8602f, 9.5477f, 9.2223f, 9.0442f, 9.042f, 9.1055f, 9.2384f, 9.4136f, 9.6039f, 9.7823f, 9.9216f, 9.9949f, 10f, 10f, 10f, 10f),
            floatArrayOf(9.45f, 9.3871f, 9.2465f, 9.1f, 9.0199f, 9.0189f, 9.0475f, 9.1073f, 9.1861f, 9.2717f, 9.352f, 9.4147f, 9.4477f, 9.45f, 9.45f, 9.45f, 9.45f),
            floatArrayOf(6.55f),
            floatArrayOf(5.45f),
            floatArrayOf(18.55f, 17.2154f, 14.2303f, 11.123f, 9.4216f, 9.4011f, 10.0079f, 11.2769f, 12.9495f, 14.767f, 16.4706f, 17.8017f, 18.5016f, 18.55f, 18.55f, 18.55f, 18.55f),
            floatArrayOf(19f, 17.6025f, 14.4768f, 11.2231f, 9.4415f, 9.42f, 10.0553f, 11.3842f, 13.1356f, 15.0387f, 16.8226f, 18.2165f, 18.9493f, 19f, 19f, 19f, 19f)
        )

        private fun layerCampusMdSettings0() = Layer(
            0f, Paint.Cap.BUTT, floatArrayOf(0.0f, 1.112f, 4.174f, 8.776f, 14.51f, 20.964f, 27.73f, 34.398f, 40.557f, 45.799f, 49.714f, 51.891f, 52.449f, 54.191f, 56.724f, 59.008f, 60.0f),
            "MCLCLCLCLCLCLCLCLCLCCLCLCLCLCLCLCLCLCLCZMCCCCZ",
            intArrayOf(0, 1, 0, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 5, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 16, 27, 28, 29, 30, 31, 32, 33, 34, 35, 34, 36, 34, 37, 34, 38, 32, 39, 30, 40, 28, 41, 16, 42, 25, 43, 23, 44, 21, 45, 19, 46, 17, 47, 16, 48, 49, 50, 51, 52, 10, 53, 54, 46, 55, 56, 4, 57, 2, 57, 1, 57, 58, 56, 59, 46, 60, 53, 61, 52, 62, 50, 63, 48, 64, 47, 65, 46, 66, 45, 67, 44, 68, 43, 69, 42, 70, 41, 65, 40, 71, 39, 72, 38, 73, 37, 74, 75, 74, 76, 74, 77, 74, 78, 73, 79, 72, 80, 71, 81, 65, 82, 70, 83, 69, 84, 68, 85, 67, 86, 66, 87, 65, 88, 64, 89, 63, 90, 91, 92, 61, 86, 60, 3, 59, 0, 58, 0, 1, 93, 94, 95, 94, 96, 97, 96, 1, 96, 98, 95, 99, 93, 99, 100, 99, 101, 98, 101, 1, 101, 97, 100, 94, 93, 94),
            layerCampusMdSettings0Part0() +
                layerCampusMdSettings0Part1() +
                layerCampusMdSettings0Part2() +
                layerCampusMdSettings0Part3()
        )

        private fun layerCampusMdSettings0Part0() = arrayOf(
            floatArrayOf(19.5f),
            floatArrayOf(12f),
            floatArrayOf(11.77f),
            floatArrayOf(19.49f),
            floatArrayOf(11.55f),
            floatArrayOf(19.47f),
            floatArrayOf(11.32f),
            floatArrayOf(21.33f),
            floatArrayOf(9.91f),
            floatArrayOf(21.73f),
            floatArrayOf(9.61f),
            floatArrayOf(21.84f),
            floatArrayOf(9.05f),
            floatArrayOf(21.59f),
            floatArrayOf(8.61f),
            floatArrayOf(19.72f),
            floatArrayOf(5.38f),
            floatArrayOf(4.94f),
            floatArrayOf(18.93f),
            floatArrayOf(4.76f),
            floatArrayOf(18.47f),
            floatArrayOf(4.96f),
            floatArrayOf(16.32f),
            floatArrayOf(5.87f),
            floatArrayOf(15.95f),
            floatArrayOf(5.61f),
            floatArrayOf(15.56f),
            floatArrayOf(15.15f),
            floatArrayOf(5.19f),
            floatArrayOf(14.86f),
            floatArrayOf(2.88f),
            floatArrayOf(14.8f)
        )

        private fun layerCampusMdSettings0Part1() = arrayOf(
            floatArrayOf(2.38f),
            floatArrayOf(14.37f),
            floatArrayOf(2f),
            floatArrayOf(13.87f),
            floatArrayOf(10.14f),
            floatArrayOf(9.63f),
            floatArrayOf(9.2f),
            floatArrayOf(9.14f),
            floatArrayOf(8.85f),
            floatArrayOf(8.44f),
            floatArrayOf(8.05f),
            floatArrayOf(7.68f),
            floatArrayOf(5.53f),
            floatArrayOf(5.07f),
            floatArrayOf(4.53f),
            floatArrayOf(4.28f),
            floatArrayOf(2.41f),
            floatArrayOf(8.62f),
            floatArrayOf(2.16f),
            floatArrayOf(9.06f),
            floatArrayOf(2.27f),
            floatArrayOf(2.67f),
            floatArrayOf(9.92f),
            floatArrayOf(11.33f),
            floatArrayOf(4.51f),
            floatArrayOf(4.5f),
            floatArrayOf(12.23f),
            floatArrayOf(12.45f),
            floatArrayOf(12.68f),
            floatArrayOf(14.09f),
            floatArrayOf(14.39f),
            floatArrayOf(14.95f)
        )

        private fun layerCampusMdSettings0Part2() = arrayOf(
            floatArrayOf(15.39f),
            floatArrayOf(18.62f),
            floatArrayOf(19.06f),
            floatArrayOf(19.24f),
            floatArrayOf(19.04f),
            floatArrayOf(18.13f),
            floatArrayOf(18.39f),
            floatArrayOf(18.81f),
            floatArrayOf(21.12f),
            floatArrayOf(21.62f),
            floatArrayOf(22f),
            floatArrayOf(10.13f),
            floatArrayOf(13.86f),
            floatArrayOf(14.36f),
            floatArrayOf(14.79f),
            floatArrayOf(14.85f),
            floatArrayOf(15.14f),
            floatArrayOf(15.55f),
            floatArrayOf(15.94f),
            floatArrayOf(16.31f),
            floatArrayOf(18.46f),
            floatArrayOf(18.92f),
            floatArrayOf(19.46f),
            floatArrayOf(19.71f),
            floatArrayOf(21.58f),
            floatArrayOf(21.83f),
            floatArrayOf(21.72f),
            floatArrayOf(14.4f),
            floatArrayOf(21.32f),
            floatArrayOf(12.04f),
            floatArrayOf(15.5f),
            floatArrayOf(10.11f)
        )

        private fun layerCampusMdSettings0Part3() = arrayOf(
            floatArrayOf(8.54f),
            floatArrayOf(13.93f),
            floatArrayOf(10.07f),
            floatArrayOf(8.5f),
            floatArrayOf(13.97f),
            floatArrayOf(15.54f)
        )
    }
}
