// Tchello Icons 0.2.2 · family profile · adapted for Canvas from original artwork
// and Material Icons / Symbols (Apache 2.0). Catalog SHA-256: 93927e07e6b4c060ea2845e45dce91d81b6dac69299f22f4b0c92582cca74664
// The caller owns the linear clock, selection, press and reduced motion.
package com.tchello.edisciplinas.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

internal class FamilyGlyph(val slot: Int) {
    val durationMs: Int get() = durationMs(slot)
    private val layers = geometry(slot)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    fun draw(canvas: Canvas, sizePx: Float, color: Int, progress: Float, rtl: Boolean = false) {
        if (sizePx <= 0f) return
        // At either endpoint use the untransformed master, even for the one-tooth turn.
        val t = if (progress > 0f && progress < 1f) progress else 0f
        val save = canvas.save()
        try {
            val scale = sizePx / 24f
            canvas.scale(scale, scale)
            if (rtl && mirrors(slot)) canvas.scale(-1f, 1f, 12f, 12f)
            paint.color = color
            for (layer in layers) {
                layer.trace(path, t)
                val angles = layer.angles
                if (angles == null || t == 0f) {
                    canvas.drawPath(path, paint)
                } else {
                    val beforeTurn = canvas.save()
                    canvas.rotate(sample(angles, t), 12f, 12f)
                    canvas.drawPath(path, paint)
                    canvas.restoreToCount(beforeTurn)
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    // Keep all contours of a layer in one winding fill. No parsing or allocation per frame.
    private class Layer(
        val angles: FloatArray?, private val ops: String,
        private val indices: IntArray, private val tracks: Array<FloatArray>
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
            0 -> arrayOf(layerCampusMdToday0(), layerCampusMdToday1())
            1 -> arrayOf(layerCampusMdSchool0(), layerCampusMdSchool1())
            2 -> arrayOf(layerCampusMdLibraryBooks0(), layerCampusMdLibraryBooks1())
            3 -> arrayOf(layerCampusMdSettings0())
            else -> error("Unknown dock slot: $slot")
        }

        private fun mirrors(slot: Int) = slot == 2

        private fun layerCampusMdToday0() = Layer(
            null,
            "MQQLQQLLQQQQLLLQQQQLLQQLQQLZMLCLCLCLCZ",
            intArrayOf(0, 1, 2, 1, 3, 4, 5, 6, 5, 7, 5, 8, 5, 9, 3, 10, 2, 11, 0, 11, 8, 11, 8, 5, 8, 12, 13, 14, 15, 16, 17, 16, 18, 16, 19, 14, 20, 12, 20, 5, 20, 11, 21, 11, 21, 5, 21, 12, 22, 14, 23, 16, 24, 16, 25, 16, 26, 14, 27, 12, 27, 5, 27, 11, 28, 11, 29, 11, 30, 10, 31, 9, 31, 8, 31, 7, 31, 6, 30, 4, 29, 1, 28, 1, 0, 1, 8, 7, 27, 7, 32, 7, 28, 33, 28, 28, 28, 34, 28, 35, 32, 36, 27, 36, 8, 36, 37, 36, 0, 35, 0, 34, 0, 28, 0, 33, 37, 7, 8, 7),
            layerCampusMdToday0Part0() +
                layerCampusMdToday0Part1()
        )

        private fun layerCampusMdToday0Part0() = arrayOf(
            floatArrayOf(5f),
            floatArrayOf(22f),
            floatArrayOf(4.175f),
            floatArrayOf(3.5875f),
            floatArrayOf(21.4125f),
            floatArrayOf(3f),
            floatArrayOf(20.825f),
            floatArrayOf(20f),
            floatArrayOf(6f),
            floatArrayOf(5.175f),
            floatArrayOf(4.5875f),
            floatArrayOf(4f),
            floatArrayOf(2.575f),
            floatArrayOf(6.2875f),
            floatArrayOf(2.2875f),
            floatArrayOf(6.575f),
            floatArrayOf(2f),
            floatArrayOf(7f),
            floatArrayOf(7.425f),
            floatArrayOf(7.7125f),
            floatArrayOf(8f),
            floatArrayOf(16f),
            floatArrayOf(16.2875f),
            floatArrayOf(16.575f),
            floatArrayOf(17f),
            floatArrayOf(17.425f),
            floatArrayOf(17.7125f),
            floatArrayOf(18f),
            floatArrayOf(19f),
            floatArrayOf(19.825f),
            floatArrayOf(20.4125f),
            floatArrayOf(21f)
        )

        private fun layerCampusMdToday0Part1() = arrayOf(
            floatArrayOf(18.5523f),
            floatArrayOf(19.5523f),
            floatArrayOf(10f),
            floatArrayOf(9.4477f),
            floatArrayOf(9f),
            floatArrayOf(5.4477f)
        )

        private fun layerCampusMdToday1() = Layer(
            null,
            "MQQQQQQQQZ",
            intArrayOf(0, 1, 2, 1, 3, 4, 5, 6, 5, 7, 5, 8, 3, 9, 2, 10, 0, 10, 11, 10, 12, 9, 13, 8, 13, 7, 13, 6, 12, 4, 11, 1, 0, 1),
            layerCampusMdToday1Part0()
        )

        private fun layerCampusMdToday1Part0() = arrayOf(
            floatArrayOf(9f, 9.3324f, 10.1895f, 11.3615f, 12.6385f, 13.8105f, 14.6676f, 15f, 15f, 15f, 15f, 15f, 15f, 14.6676f, 13.8105f, 12.6385f, 11.3615f, 10.1895f, 9.3324f, 9f, 9f, 9f, 9f, 9f, 9f),
            floatArrayOf(15.5f, 15.447f, 15.3358f, 15.2537f, 15.2537f, 15.3358f, 15.447f, 15.5f, 15.8664f, 16.6985f, 17.5865f, 18.2424f, 18.5f, 18.447f, 18.3358f, 18.2537f, 18.2537f, 18.3358f, 18.447f, 18.5f, 18.2424f, 17.5865f, 16.6985f, 15.8664f, 15.5f),
            floatArrayOf(7.95f, 8.2596f, 9.0657f, 10.1967f, 11.4737f, 12.6867f, 13.5949f, 13.95f, 13.9724f, 14.0066f, 14.0066f, 13.9724f, 13.95f, 13.5949f, 12.6867f, 11.4737f, 10.1967f, 9.0657f, 8.2596f, 7.95f, 7.9724f, 8.0066f, 8.0066f, 7.9724f, 7.95f),
            floatArrayOf(7.225f, 7.5189f, 8.2897f, 9.3925f, 10.6695f, 11.9107f, 12.8542f, 13.225f, 13.2628f, 13.3207f, 13.3207f, 13.2628f, 13.225f, 12.8542f, 11.9107f, 10.6695f, 9.3925f, 8.2897f, 7.5189f, 7.225f, 7.2628f, 7.3207f, 7.3207f, 7.2628f, 7.225f),
            floatArrayOf(14.775f, 14.7374f, 14.6584f, 14.6001f, 14.6001f, 14.6584f, 14.7374f, 14.775f, 15.1256f, 15.9321f, 16.8201f, 17.5016f, 17.775f, 17.7374f, 17.6584f, 17.6001f, 17.6001f, 17.6584f, 17.7374f, 17.775f, 17.5016f, 16.8201f, 15.9321f, 15.1256f, 14.775f),
            floatArrayOf(6.5f, 6.7782f, 7.5138f, 8.5883f, 9.8652f, 11.1348f, 12.1135f, 12.5f, 12.5533f, 12.6348f, 12.6348f, 12.5533f, 12.5f, 12.1135f, 11.1348f, 9.8652f, 8.5883f, 7.5138f, 6.7782f, 6.5f, 6.5533f, 6.6348f, 6.6348f, 6.5533f, 6.5f),
            floatArrayOf(14.05f, 14.0277f, 13.981f, 13.9465f, 13.9465f, 13.981f, 14.0277f, 14.05f, 14.3849f, 15.1658f, 16.0538f, 16.7609f, 17.05f, 17.0277f, 16.981f, 16.9465f, 16.9465f, 16.981f, 17.0277f, 17.05f, 16.7609f, 16.0538f, 15.1658f, 14.3849f, 14.05f),
            floatArrayOf(13f, 13f, 13f, 13f, 13f, 13f, 13f, 13f, 13.312f, 14.056f, 14.944f, 15.688f, 16f, 16f, 16f, 16f, 16f, 16f, 16f, 16f, 15.688f, 14.944f, 14.056f, 13.312f, 13f),
            floatArrayOf(11.95f, 11.9723f, 12.019f, 12.0535f, 12.0535f, 12.019f, 11.9723f, 11.95f, 12.2391f, 12.9462f, 13.8342f, 14.6151f, 14.95f, 14.9723f, 15.019f, 15.0535f, 15.0535f, 15.019f, 14.9723f, 14.95f, 14.6151f, 13.8342f, 12.9462f, 12.2391f, 11.95f),
            floatArrayOf(11.225f, 11.2626f, 11.3416f, 11.3999f, 11.3999f, 11.3416f, 11.2626f, 11.225f, 11.4984f, 12.1799f, 13.0679f, 13.8744f, 14.225f, 14.2626f, 14.3416f, 14.3999f, 14.3999f, 14.3416f, 14.2626f, 14.225f, 13.8744f, 13.0679f, 12.1799f, 11.4984f, 11.225f),
            floatArrayOf(10.5f, 10.553f, 10.6642f, 10.7463f, 10.7463f, 10.6642f, 10.553f, 10.5f, 10.7576f, 11.4135f, 12.3015f, 13.1336f, 13.5f, 13.553f, 13.6642f, 13.7463f, 13.7463f, 13.6642f, 13.553f, 13.5f, 13.1336f, 12.3015f, 11.4135f, 10.7576f, 10.5f),
            floatArrayOf(10.05f, 10.4051f, 11.3133f, 12.5263f, 13.8033f, 14.9343f, 15.7404f, 16.05f, 16.0276f, 15.9934f, 15.9934f, 16.0276f, 16.05f, 15.7404f, 14.9343f, 13.8033f, 12.5263f, 11.3133f, 10.4051f, 10.05f, 10.0276f, 9.9934f, 9.9934f, 10.0276f, 10.05f),
            floatArrayOf(10.775f, 11.1458f, 12.0893f, 13.3305f, 14.6075f, 15.7103f, 16.4811f, 16.775f, 16.7372f, 16.6793f, 16.6793f, 16.7372f, 16.775f, 16.4811f, 15.7103f, 14.6075f, 13.3305f, 12.0893f, 11.1458f, 10.775f, 10.7372f, 10.6793f, 10.6793f, 10.7372f, 10.775f),
            floatArrayOf(11.5f, 11.8865f, 12.8652f, 14.1348f, 15.4117f, 16.4862f, 17.2218f, 17.5f, 17.4467f, 17.3652f, 17.3652f, 17.4467f, 17.5f, 17.2218f, 16.4862f, 15.4117f, 14.1348f, 12.8652f, 11.8865f, 11.5f, 11.4467f, 11.3652f, 11.3652f, 11.4467f, 11.5f)
        )

        private fun layerCampusMdSchool0() = Layer(
            null,
            "MQQLQQQQLQQQQLQQLQQZMQLQQLQLQQLQQQQLQQZ",
            intArrayOf(0, 1, 0, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 16, 18, 16, 19, 14, 20, 12, 21, 10, 22, 2, 23, 24, 25, 26, 27, 28, 27, 29, 27, 30, 31, 17, 32, 17, 32, 33, 21, 34, 35, 36, 17, 36, 37, 36, 9, 34, 7, 38, 5, 39, 3, 40, 0, 41, 0, 1, 42, 43, 42, 44, 45, 46, 9, 47, 37, 48, 17, 48, 35, 48, 21, 47, 49, 46, 50, 44, 50, 43, 50, 51, 50, 52, 53, 54, 55, 56, 57, 58, 21, 59, 20, 60, 19, 61, 18, 62, 17, 62, 15, 62, 13, 61, 11, 60, 9, 59, 63, 58, 64, 56, 65, 54, 42, 52, 42, 51),
            layerCampusMdSchool0Part0() +
                layerCampusMdSchool0Part1() +
                layerCampusMdSchool0Part2()
        )

        private fun layerCampusMdSchool0Part0() = arrayOf(
            floatArrayOf(1.3f),
            floatArrayOf(9f),
            floatArrayOf(8.725f),
            floatArrayOf(1.4125f),
            floatArrayOf(8.5f),
            floatArrayOf(1.525f),
            floatArrayOf(8.275f),
            floatArrayOf(1.8f),
            floatArrayOf(8.125f),
            floatArrayOf(10.25f),
            floatArrayOf(3.525f),
            floatArrayOf(10.475f),
            floatArrayOf(3.4f),
            floatArrayOf(10.7125f),
            floatArrayOf(3.3375f),
            floatArrayOf(10.95f),
            floatArrayOf(3.275f),
            floatArrayOf(11.2f),
            floatArrayOf(11.45f),
            floatArrayOf(11.6875f),
            floatArrayOf(11.925f),
            floatArrayOf(12.15f),
            floatArrayOf(21.675f),
            floatArrayOf(21.925f),
            floatArrayOf(8.85f),
            floatArrayOf(22.0625f),
            floatArrayOf(9.0875f),
            floatArrayOf(22.2f),
            floatArrayOf(9.325f),
            floatArrayOf(9.6f),
            floatArrayOf(10.6f),
            floatArrayOf(21.2f)
        )

        private fun layerCampusMdSchool0Part1() = arrayOf(
            floatArrayOf(20.2f),
            floatArrayOf(10.1f),
            floatArrayOf(14.475f),
            floatArrayOf(11.7f),
            floatArrayOf(14.725f),
            floatArrayOf(10.7f),
            floatArrayOf(9.875f),
            floatArrayOf(9.725f),
            floatArrayOf(9.5f),
            floatArrayOf(9.275f),
            floatArrayOf(4.9f),
            floatArrayOf(14.11f),
            floatArrayOf(13.565f),
            floatArrayOf(5.38f),
            floatArrayOf(13.826f),
            floatArrayOf(16.475f),
            floatArrayOf(16.725f),
            floatArrayOf(17.02f),
            floatArrayOf(17.5f),
            floatArrayOf(16.71f),
            floatArrayOf(17.26f),
            floatArrayOf(17.225f),
            floatArrayOf(17.735f),
            floatArrayOf(16.95f),
            floatArrayOf(18.21f),
            floatArrayOf(16.45f),
            floatArrayOf(18.485f),
            floatArrayOf(20.825f),
            floatArrayOf(20.95f),
            floatArrayOf(21.0125f),
            floatArrayOf(21.075f),
            floatArrayOf(5.95f)
        )

        private fun layerCampusMdSchool0Part2() = arrayOf(
            floatArrayOf(5.45f),
            floatArrayOf(5.175f)
        )

        private fun layerCampusMdSchool1() = Layer(
            null,
            "MLQCQQQQCZ",
            intArrayOf(0, 1, 0, 2, 3, 4, 5, 6, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 0, 30, 0, 1),
            layerCampusMdSchool1Part0()
        )

        private fun layerCampusMdSchool1Part0() = arrayOf(
            floatArrayOf(20.2f),
            floatArrayOf(10.1f),
            floatArrayOf(8.7f),
            floatArrayOf(21.95f),
            floatArrayOf(8.85f),
            floatArrayOf(22.2f),
            floatArrayOf(9.6f),
            floatArrayOf(10.82f),
            floatArrayOf(22.2f, 22.0645f, 21.7315f, 21.3901f, 21.2461f, 21.3274f, 21.5527f, 21.8718f, 22.2173f, 22.5208f, 22.7266f, 22.7991f, 22.7425f, 22.5865f, 22.37f, 22.1497f, 21.9861f, 21.9257f, 21.9394f, 21.9778f, 22.033f, 22.094f, 22.1488f, 22.1866f, 22.2f),
            floatArrayOf(13.7f, 13.7349f, 13.7983f, 13.8315f, 13.836f, 13.8341f, 13.8196f, 13.7754f, 13.6952f, 13.5951f, 13.5102f, 13.4768f, 13.503f, 13.5695f, 13.6484f, 13.7136f, 13.7527f, 13.7652f, 13.7624f, 13.7545f, 13.7423f, 13.7278f, 13.7138f, 13.7037f, 13.7f),
            floatArrayOf(22.2f, 21.9708f, 21.4118f, 20.8443f, 20.6067f, 20.7408f, 21.1139f, 21.6467f, 22.2293f, 22.7465f, 23.1f, 23.2254f, 23.1276f, 22.859f, 22.4889f, 22.1149f, 21.8387f, 21.7372f, 21.7602f, 21.8247f, 21.9178f, 22.0208f, 22.1133f, 22.1772f, 22.2f),
            floatArrayOf(16.2f, 16.2332f, 16.2778f, 16.2712f, 16.2529f, 16.2643f, 16.2808f, 16.2653f, 16.1951f, 16.0849f, 15.9822f, 15.9402f, 15.9732f, 16.0546f, 16.1456f, 16.2133f, 16.2483f, 16.258f, 16.256f, 16.2498f, 16.2396f, 16.2267f, 16.2136f, 16.2037f, 16.2f),
            floatArrayOf(22.2f, 21.9549f, 21.3574f, 20.7516f, 20.4981f, 20.6411f, 21.0394f, 21.6084f, 22.2313f, 22.7848f, 23.1635f, 23.2978f, 23.193f, 22.9054f, 22.5091f, 22.109f, 21.8137f, 21.7051f, 21.7297f, 21.7987f, 21.8982f, 22.0083f, 22.1073f, 22.1756f, 22.2f),
            floatArrayOf(16.625f, 16.6579f, 16.6993f, 16.6859f, 16.6638f, 16.6775f, 16.6992f, 16.6885f, 16.6201f, 16.5081f, 16.4024f, 16.359f, 16.3931f, 16.4771f, 16.5701f, 16.6383f, 16.6726f, 16.6818f, 16.6799f, 16.674f, 16.6642f, 16.6515f, 16.6385f, 16.6287f, 16.625f),
            floatArrayOf(21.9125f, 21.6569f, 21.0355f, 20.4082f, 20.1466f, 20.2942f, 20.7059f, 21.2962f, 21.9452f, 22.5244f, 22.9222f, 23.0635f, 22.9533f, 22.6509f, 22.2356f, 21.8175f, 21.5097f, 21.3967f, 21.4224f, 21.4941f, 21.5977f, 21.7125f, 21.8157f, 21.8871f, 21.9125f),
            floatArrayOf(16.9125f, 16.9344f, 16.9477f, 16.9037f, 16.8682f, 16.8895f, 16.9318f, 16.949f, 16.909f, 16.8204f, 16.7296f, 16.6913f, 16.7215f, 16.7942f, 16.8709f, 16.9218f, 16.9427f, 16.9468f, 16.946f, 16.9433f, 16.9381f, 16.9305f, 16.9219f, 16.9151f, 16.9125f),
            floatArrayOf(21.625f, 21.3588f, 20.7136f, 20.0649f, 19.7951f, 19.9472f, 20.3724f, 20.984f, 21.6591f, 22.2641f, 22.6809f, 22.8293f, 22.7135f, 22.3965f, 21.9621f, 21.526f, 21.2058f, 21.0884f, 21.115f, 21.1896f, 21.2973f, 21.4167f, 21.5242f, 21.5985f, 21.625f),
            floatArrayOf(17.2f, 17.2109f, 17.1961f, 17.1216f, 17.0726f, 17.1015f, 17.1644f, 17.2094f, 17.1979f, 17.1327f, 17.0568f, 17.0236f, 17.0498f, 17.1114f, 17.1718f, 17.2052f, 17.2127f, 17.2118f, 17.2122f, 17.2127f, 17.212f, 17.2094f, 17.2053f, 17.2015f, 17.2f),
            floatArrayOf(21.2f, 20.9341f, 20.2921f, 19.6502f, 19.3843f, 19.5341f, 19.954f, 20.5607f, 21.2341f, 21.8408f, 22.2606f, 22.4105f, 22.2935f, 21.974f, 21.5375f, 21.1011f, 20.7815f, 20.6646f, 20.6911f, 20.7654f, 20.8727f, 20.9919f, 21.0992f, 21.1735f, 21.2f),
            floatArrayOf(17.2f, 17.195f, 17.1417f, 17.0288f, 16.9639f, 17.0018f, 17.0898f, 17.1712f, 17.1999f, 17.171f, 17.1203f, 17.096f, 17.1153f, 17.1577f, 17.192f, 17.1993f, 17.1877f, 17.1798f, 17.1817f, 17.1867f, 17.1925f, 17.1969f, 17.1993f, 17.2f, 17.2f),
            floatArrayOf(20.775f, 20.5094f, 19.8706f, 19.2354f, 18.9734f, 19.121f, 19.5356f, 20.1374f, 20.8091f, 21.4175f, 21.8404f, 21.9917f, 21.8736f, 21.5515f, 21.113f, 20.6761f, 20.3573f, 20.2408f, 20.2672f, 20.3412f, 20.4482f, 20.567f, 20.6742f, 20.7485f, 20.775f),
            floatArrayOf(17.2f, 17.1791f, 17.0874f, 16.936f, 16.8552f, 16.9021f, 17.0152f, 17.1329f, 17.202f, 17.2094f, 17.1838f, 17.1685f, 17.1807f, 17.204f, 17.2122f, 17.1934f, 17.1626f, 17.1477f, 17.1513f, 17.1607f, 17.1729f, 17.1845f, 17.1933f, 17.1984f, 17.2f),
            floatArrayOf(20.4875f, 20.2329f, 19.6222f, 19.0176f, 18.769f, 18.909f, 19.303f, 19.877f, 20.5202f, 21.1052f, 21.5132f, 21.6594f, 21.5453f, 21.2344f, 20.8122f, 20.3926f, 20.0872f, 19.9758f, 20.001f, 20.0718f, 20.1742f, 20.2881f, 20.3909f, 20.4621f, 20.4875f),
            floatArrayOf(16.9125f, 16.881f, 16.7655f, 16.5927f, 16.5037f, 16.5551f, 16.6817f, 16.8207f, 16.9158f, 16.949f, 16.9425f, 16.9342f, 16.941f, 16.9496f, 16.9387f, 16.9019f, 16.8587f, 16.8394f, 16.8439f, 16.8561f, 16.8724f, 16.8887f, 16.9017f, 16.9098f, 16.9125f),
            floatArrayOf(20.2f, 19.9563f, 19.3739f, 18.7998f, 18.5646f, 18.6969f, 19.0704f, 19.6165f, 20.2313f, 20.793f, 21.186f, 21.3271f, 21.2169f, 20.9173f, 20.5113f, 20.1092f, 19.8172f, 19.7108f, 19.7349f, 19.8025f, 19.9003f, 20.0092f, 20.1075f, 20.1756f, 20.2f),
            floatArrayOf(16.625f, 16.583f, 16.4436f, 16.2494f, 16.1523f, 16.2082f, 16.3482f, 16.5084f, 16.6297f, 16.6886f, 16.7012f, 16.7f, 16.7012f, 16.6951f, 16.6652f, 16.6104f, 16.5547f, 16.531f, 16.5365f, 16.5516f, 16.572f, 16.5929f, 16.6101f, 16.6212f, 16.625f),
            floatArrayOf(20.2f, 19.9722f, 19.4282f, 18.8926f, 18.6733f, 18.7967f, 19.145f, 19.6548f, 20.2293f, 20.7546f, 21.1225f, 21.2546f, 21.1515f, 20.871f, 20.4911f, 20.1151f, 19.8422f, 19.7428f, 19.7653f, 19.8285f, 19.9199f, 20.0216f, 20.1135f, 20.1772f, 20.2f),
            floatArrayOf(16.2f, 16.1583f, 16.0221f, 15.8346f, 15.7414f, 15.7951f, 15.9298f, 16.0852f, 16.2047f, 16.2654f, 16.2809f, 16.2812f, 16.2812f, 16.2727f, 16.2406f, 16.1855f, 16.1305f, 16.1072f, 16.1126f, 16.1273f, 16.1474f, 16.1681f, 16.1852f, 16.1962f, 16.2f),
            floatArrayOf(20.2f, 20.0659f, 19.7479f, 19.4383f, 19.3126f, 19.3832f, 19.5837f, 19.8799f, 20.2173f, 20.529f, 20.749f, 20.8284f, 20.7664f, 20.5984f, 20.3723f, 20.1499f, 19.9896f, 19.9314f, 19.9445f, 19.9815f, 20.0351f, 20.0949f, 20.149f, 20.1866f, 20.2f),
            floatArrayOf(13.7f, 13.66f, 13.5426f, 13.3949f, 13.3245f, 13.3649f, 13.4686f, 13.5953f, 13.7048f, 13.7756f, 13.809f, 13.8178f, 13.8111f, 13.7876f, 13.7435f, 13.6857f, 13.6348f, 13.6143f, 13.6191f, 13.632f, 13.6501f, 13.6691f, 13.6854f, 13.6962f, 13.7f),
            floatArrayOf(11.32f)
        )

        private fun layerCampusMdLibraryBooks0() = Layer(
            null,
            "MCCLCLCCLCZ",
            intArrayOf(0, 1, 0, 2, 3, 4, 5, 4, 6, 4, 7, 2, 7, 1, 7, 8, 7, 9, 10, 11, 12, 11, 13, 11, 14, 11, 15, 16, 15, 17, 15, 18, 14, 19, 13, 19, 20, 19, 21, 19, 0, 22, 0, 23),
            layerCampusMdLibraryBooks0Part0()
        )

        private fun layerCampusMdLibraryBooks0Part0() = arrayOf(
            floatArrayOf(2f),
            floatArrayOf(7.5f),
            floatArrayOf(6.9477f),
            floatArrayOf(2.4477f),
            floatArrayOf(6.5f),
            floatArrayOf(3f),
            floatArrayOf(3.5523f),
            floatArrayOf(4f),
            floatArrayOf(19f),
            floatArrayOf(19.5523f),
            floatArrayOf(4.4477f),
            floatArrayOf(20f),
            floatArrayOf(5f),
            floatArrayOf(16.5f),
            floatArrayOf(17.0523f),
            floatArrayOf(17.5f),
            floatArrayOf(20.4477f),
            floatArrayOf(21f),
            floatArrayOf(21.5523f),
            floatArrayOf(22f),
            floatArrayOf(4.5f),
            floatArrayOf(3.1193f),
            floatArrayOf(20.8807f),
            floatArrayOf(19.5f)
        )

        private fun layerCampusMdLibraryBooks1() = Layer(
            null,
            "MLCLCLCLCZMCCLCCZMCCLCCZMCCLCCZ",
            intArrayOf(0, 1, 2, 1, 3, 1, 4, 5, 4, 6, 4, 7, 4, 8, 3, 9, 2, 9, 0, 9, 10, 9, 11, 8, 11, 7, 11, 6, 11, 5, 10, 1, 0, 1, 12, 13, 14, 13, 15, 16, 15, 11, 15, 17, 14, 18, 12, 18, 19, 18, 20, 18, 21, 17, 21, 11, 21, 16, 20, 13, 19, 13, 12, 22, 14, 22, 15, 23, 15, 24, 15, 25, 14, 26, 12, 26, 27, 26, 28, 26, 29, 25, 29, 24, 29, 23, 28, 22, 27, 22, 12, 30, 14, 30, 15, 31, 15, 32, 15, 33, 14, 34, 12, 34, 35, 34, 36, 34, 37, 33, 37, 32, 37, 31, 36, 30, 35, 30),
            layerCampusMdLibraryBooks1Part0() +
                layerCampusMdLibraryBooks1Part1()
        )

        private fun layerCampusMdLibraryBooks1Part0() = arrayOf(
            floatArrayOf(8.25f),
            floatArrayOf(2.5f),
            floatArrayOf(19.25f),
            floatArrayOf(20.4926f),
            floatArrayOf(21.5f),
            floatArrayOf(3.5074f),
            floatArrayOf(4.75f),
            floatArrayOf(15.75f),
            floatArrayOf(16.9926f),
            floatArrayOf(18f),
            floatArrayOf(7.0074f),
            floatArrayOf(6f),
            floatArrayOf(9.5f),
            floatArrayOf(5f),
            floatArrayOf(8.9477f),
            floatArrayOf(8.5f),
            floatArrayOf(5.4477f),
            floatArrayOf(6.5523f),
            floatArrayOf(7f),
            floatArrayOf(18f, 16.75f, 14f, 11.25f, 10f, 10.224f, 10.832f, 11.728f, 12.816f, 14f, 15.184f, 16.272f, 17.168f, 17.776f, 18f, 18f, 18f, 18f, 18f, 18f, 18f, 18f, 18f, 18f, 18f),
            floatArrayOf(18.5523f, 17.3023f, 14.5523f, 11.8023f, 10.5523f, 10.7763f, 11.3843f, 12.2803f, 13.3683f, 14.5523f, 15.7363f, 16.8243f, 17.7203f, 18.3283f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f),
            floatArrayOf(19f, 17.75f, 15f, 12.25f, 11f, 11.224f, 11.832f, 12.728f, 13.816f, 15f, 16.184f, 17.272f, 18.168f, 18.776f, 19f, 19f, 19f, 19f, 19f, 19f, 19f, 19f, 19f, 19f, 19f),
            floatArrayOf(9f),
            floatArrayOf(9.4477f),
            floatArrayOf(10f),
            floatArrayOf(10.5523f),
            floatArrayOf(11f),
            floatArrayOf(18f, 18f, 18f, 18f, 18f, 18f, 16.75f, 14f, 11.25f, 10f, 10.224f, 10.832f, 11.728f, 12.816f, 14f, 15.184f, 16.272f, 17.168f, 17.776f, 18f, 18f, 18f, 18f, 18f, 18f),
            floatArrayOf(18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 17.3023f, 14.5523f, 11.8023f, 10.5523f, 10.7763f, 11.3843f, 12.2803f, 13.3683f, 14.5523f, 15.7363f, 16.8243f, 17.7203f, 18.3283f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f, 18.5523f),
            floatArrayOf(19f, 19f, 19f, 19f, 19f, 19f, 17.75f, 15f, 12.25f, 11f, 11.224f, 11.832f, 12.728f, 13.816f, 15f, 16.184f, 17.272f, 18.168f, 18.776f, 19f, 19f, 19f, 19f, 19f, 19f),
            floatArrayOf(13f),
            floatArrayOf(13.4477f)
        )

        private fun layerCampusMdLibraryBooks1Part1() = arrayOf(
            floatArrayOf(14f),
            floatArrayOf(14.5523f),
            floatArrayOf(15f),
            floatArrayOf(14f, 14f, 14f, 14f, 14f, 14f, 14f, 14f, 14f, 14f, 14f, 13.375f, 12f, 10.625f, 10f, 10.112f, 10.416f, 10.864f, 11.408f, 12f, 12.592f, 13.136f, 13.584f, 13.888f, 14f),
            floatArrayOf(14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 14.5523f, 13.9273f, 12.5523f, 11.1773f, 10.5523f, 10.6643f, 10.9683f, 11.4163f, 11.9603f, 12.5523f, 13.1443f, 13.6883f, 14.1363f, 14.4403f, 14.5523f),
            floatArrayOf(15f, 15f, 15f, 15f, 15f, 15f, 15f, 15f, 15f, 15f, 15f, 14.375f, 13f, 11.625f, 11f, 11.112f, 11.416f, 11.864f, 12.408f, 13f, 13.592f, 14.136f, 14.584f, 14.888f, 15f)
        )

        private fun layerCampusMdSettings0() = Layer(
            floatArrayOf(0.0f, 1.112f, 4.174f, 8.776f, 14.51f, 20.964f, 27.73f, 34.398f, 40.557f, 45.799f, 49.714f, 51.891f, 52.449f, 54.191f, 56.724f, 59.008f, 60.0f),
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
