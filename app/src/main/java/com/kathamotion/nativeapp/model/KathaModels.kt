package com.kathamotion.nativeapp.model

import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

data class KathaProject(
    val title: String = "KathaMotion Story",
    val fps: Int = 30,
    val palettes: Map<String, PaletteDef> = emptyMap(),
    val scenes: Map<String, SceneDef> = emptyMap(),
    val actors: Map<String, ActorDef> = emptyMap(),
    val shots: List<ShotDef> = emptyList()
) {
    val totalDurationSec: Float
        get() = shots.sumOf { it.duration.toDouble() }.toFloat().coerceAtLeast(0.1f)
}

data class PaletteDef(
    val sky: List<Int> = listOf(Color.parseColor("#060a14"), Color.parseColor("#101e2e"), Color.parseColor("#1e3645")),
    val rimCool: Int = Color.parseColor("#7fc5c0"),
    val rimWarm: Int = Color.parseColor("#f4c86a"),
    val tint: Int = Color.argb(36, 12, 26, 38),
    val vignette: Float = 0.35f
)

data class PrimitiveDef(
    val type: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 0f,
    val h: Float = 0f,
    val r: Float = 0f,
    val x1: Float = 0f,
    val y1: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val fill: Int? = null,
    val stroke: Int? = null,
    val color: Int? = null,
    val lw: Float = 3f,
    val alpha: Float = 1f,
    val pts: List<Pair<Float, Float>> = emptyList(),
    val animAmp: Float = 0f,
    val animFreq: Float = 0f,
    val repeatCount: Int = 0,
    val repeatStartX: Float = 0f,
    val repeatStepX: Float = 0f,
    val repeatTemplate: PrimitiveDef? = null
)

data class SceneDef(
    val floorY: Float = 860f,
    val floorGrad: List<Int> = listOf(Color.parseColor("#29221d"), Color.parseColor("#14100d")),
    val bg: List<PrimitiveDef> = emptyList(),
    val fg: List<PrimitiveDef> = emptyList(),
    val angles: Map<String, SceneDef> = emptyMap()
)

data class ActorDef(
    val id: String,
    val name: String,
    val scale: Float = 1.0f,
    val build: String = "athletic",
    val hairStyle: String = "pompadour",
    val outfit: String = "blazer_casual",
    val beardStyle: String = "none",
    val skin: Int = Color.parseColor("#e5b08a"),
    val hair: Int = Color.parseColor("#1e1614"),
    val primary: Int = Color.parseColor("#243b5e"),
    val secondary: Int = Color.parseColor("#1e293b"),
    val accent: Int = Color.parseColor("#f8fafc"),
    val shoeColor: Int = Color.parseColor("#1e293b"),
    val eyeColor: Int = Color.WHITE,
    val irisColor: Int = Color.parseColor("#4a2e1b"),
    val lipColor: Int = Color.parseColor("#bc6f60")
)

data class CameraDef(
    val shotType: String = "wide",
    val focus: String = "",
    val zoom0: Float = 1.0f,
    val zoom1: Float = 1.06f,
    val x0: Float = 0f,
    val x1: Float = 0f,
    val y0: Float = 0f,
    val y1: Float = 0f,
    val shake: Float = 0f
)

data class CastMember(
    val actor: String,
    val x: Float = 0.5f,
    val x1: Float = 0.5f,
    val y: Float = 0.81f,
    val view: String = "front",
    val facing: Int = 1,
    val motion: String = "stand_gentle",
    val expression: String = "neutral",
    val talking: Boolean = false
)

data class ShotDef(
    val id: String,
    val scene: String = "night_room",
    val palette: String = "warm_room",
    val duration: Float = 4.0f,
    val transitionIn: String = "cut",
    val camera: CameraDef = CameraDef(),
    val speaker: String = "",
    val ttsText: String = "",
    val caption: String = "",
    val cast: List<CastMember> = emptyList()
)

object KathaJsonParser {

    fun autoFixJson(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```")) {
            s = s.replace(Regex("^```[a-zA-Z]*\\s*"), "").replace(Regex("\\s*```$"), "")
        }
        s = s.replace(Regex(",\\s*([}\\]])"), "$1")
        return s.trim()
    }

    fun parse(rawJson: String): Result<KathaProject> {
        return try {
            val root = JSONObject(autoFixJson(rawJson))
            val meta = root.optJSONObject("meta")
            val title = meta?.optString("title", "KathaMotion Story") ?: "KathaMotion Story"
            val fps = meta?.optInt("fps", 30)?.coerceIn(15, 60) ?: 30

            val palettes = mutableMapOf<String, PaletteDef>()
            root.optJSONObject("palettes")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val p = obj.optJSONObject(k) ?: continue
                    palettes[k] = PaletteDef(
                        sky = parseColorList(p.optJSONArray("sky"), listOf(Color.parseColor("#060a14"), Color.parseColor("#1e3645"))),
                        rimCool = parseColorSafe(p.optString("rimCool"), Color.parseColor("#7fc5c0")),
                        rimWarm = parseColorSafe(p.optString("rimWarm"), Color.parseColor("#f4c86a")),
                        tint = parseColorSafe(p.optString("tint"), Color.argb(32, 12, 26, 38)),
                        vignette = p.optDouble("vignette", 0.35).toFloat().coerceIn(0f, 1f)
                    )
                }
            }

            val scenes = mutableMapOf<String, SceneDef>()
            root.optJSONObject("scenes")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val sObj = obj.optJSONObject(k) ?: continue
                    scenes[k] = parseScene(sObj)
                }
            }

            val actors = mutableMapOf<String, ActorDef>()
            root.optJSONObject("actors")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val a = obj.optJSONObject(k) ?: continue
                    actors[k] = ActorDef(
                        id = k,
                        name = a.optString("name", k),
                        scale = a.optDouble("scale", 1.0).toFloat().coerceIn(0.4f, 2.0f),
                        build = a.optString("build", "athletic"),
                        hairStyle = a.optString("hairStyle", "pompadour"),
                        outfit = a.optString("outfit", "blazer_casual"),
                        beardStyle = a.optString("beardStyle", a.optString("facialHair", "none")),
                        skin = parseColorSafe(a.optString("skin"), Color.parseColor("#e5b08a")),
                        hair = parseColorSafe(a.optString("hair"), Color.parseColor("#1e1614")),
                        primary = parseColorSafe(a.optString("primary"), Color.parseColor("#243b5e")),
                        secondary = parseColorSafe(a.optString("secondary"), Color.parseColor("#1e293b")),
                        accent = parseColorSafe(a.optString("accent"), Color.parseColor("#f8fafc")),
                        shoeColor = parseColorSafe(a.optString("shoeColor"), Color.parseColor("#1e293b")),
                        eyeColor = parseColorSafe(a.optString("eyeColor"), Color.WHITE),
                        irisColor = parseColorSafe(a.optString("irisColor"), Color.parseColor("#4a2e1b")),
                        lipColor = parseColorSafe(a.optString("lipColor"), Color.parseColor("#bc6f60"))
                    )
                }
            }

            val shots = mutableListOf<ShotDef>()
            root.optJSONArray("shots")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val sh = arr.optJSONObject(i) ?: continue
                    val camObj = sh.optJSONObject("camera")
                    val cam = if (camObj != null) {
                        CameraDef(
                            shotType = camObj.optString("shot_type", "wide"),
                            focus = camObj.optString("focus", ""),
                            zoom0 = camObj.optDouble("zoom0", 1.0).toFloat(),
                            zoom1 = camObj.optDouble("zoom1", 1.06).toFloat(),
                            x0 = camObj.optDouble("x0", 0.0).toFloat(),
                            x1 = camObj.optDouble("x1", 0.0).toFloat(),
                            y0 = camObj.optDouble("y0", 0.0).toFloat(),
                            y1 = camObj.optDouble("y1", 0.0).toFloat(),
                            shake = camObj.optDouble("shake", 0.0).toFloat()
                        )
                    } else CameraDef()

                    val castList = mutableListOf<CastMember>()
                    sh.optJSONArray("cast")?.let { cArr ->
                        for (j in 0 until cArr.length()) {
                            val c = cArr.optJSONObject(j) ?: continue
                            val startX = c.optDouble("x", 0.5).toFloat()
                            castList.add(
                                CastMember(
                                    actor = c.optString("actor", ""),
                                    x = startX,
                                    x1 = c.optDouble("x1", startX.toDouble()).toFloat(),
                                    y = c.optDouble("y", 0.81).toFloat(),
                                    view = c.optString("view", "front"),
                                    facing = c.optInt("facing", 1),
                                    motion = c.optString("motion", "stand_gentle"),
                                    expression = c.optString("expression", "neutral"),
                                    talking = c.optBoolean("talking", false)
                                )
                            )
                        }
                    }

                    shots.add(
                        ShotDef(
                            id = sh.optString("id", "s${i + 1}"),
                            scene = sh.optString("scene", scenes.keys.firstOrNull() ?: "night_room"),
                            palette = sh.optString("palette", palettes.keys.firstOrNull() ?: "warm_room"),
                            duration = sh.optDouble("duration", 4.0).toFloat().coerceIn(0.5f, 30f),
                            transitionIn = sh.optString("transition_in", "cut"),
                            camera = cam,
                            speaker = sh.optString("speaker", ""),
                            ttsText = sh.optString("tts_text", ""),
                            caption = sh.optString("caption", ""),
                            cast = castList
                        )
                    )
                }
            }

            Result.success(
                KathaProject(
                    title = title,
                    fps = fps,
                    palettes = palettes,
                    scenes = scenes,
                    actors = actors,
                    shots = shots
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseScene(obj: JSONObject): SceneDef {
        val angles = mutableMapOf<String, SceneDef>()
        obj.optJSONObject("angles")?.let { aObj ->
            val keys = aObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val sub = aObj.optJSONObject(k) ?: continue
                angles[k] = parseScene(sub)
            }
        }
        return SceneDef(
            floorY = obj.optDouble("floorY", 860.0).toFloat(),
            floorGrad = parseColorList(obj.optJSONArray("floorGrad"), listOf(Color.parseColor("#29221d"), Color.parseColor("#14100d"))),
            bg = parsePrimitives(obj.optJSONArray("bg")),
            fg = parsePrimitives(obj.optJSONArray("fg")),
            angles = angles
        )
    }

    private fun parsePrimitives(arr: JSONArray?): List<PrimitiveDef> {
        if (arr == null) return emptyList()
        val list = mutableListOf<PrimitiveDef>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(parsePrimitive(o))
        }
        return list
    }

    private fun parsePrimitive(o: JSONObject): PrimitiveDef {
        val pts = mutableListOf<Pair<Float, Float>>()
        o.optJSONArray("pts")?.let { pArr ->
            for (i in 0 until pArr.length()) {
                val pair = pArr.optJSONArray(i)
                if (pair != null && pair.length() >= 2) {
                    pts.add(pair.optDouble(0, 0.0).toFloat() to pair.optDouble(1, 0.0).toFloat())
                }
            }
        }
        val anim = o.optJSONObject("anim")
        val templateObj = o.optJSONObject("template")
        return PrimitiveDef(
            type = o.optString("type", "rect"),
            x = o.optDouble("x", 0.0).toFloat(),
            y = o.optDouble("y", 0.0).toFloat(),
            w = o.optDouble("w", 0.0).toFloat(),
            h = o.optDouble("h", 0.0).toFloat(),
            r = o.optDouble("r", 0.0).toFloat(),
            x1 = o.optDouble("x1", 0.0).toFloat(),
            y1 = o.optDouble("y1", 0.0).toFloat(),
            x2 = o.optDouble("x2", 0.0).toFloat(),
            y2 = o.optDouble("y2", 0.0).toFloat(),
            fill = if (o.has("fill")) parseColorSafe(o.optString("fill"), Color.TRANSPARENT) else null,
            stroke = if (o.has("stroke")) parseColorSafe(o.optString("stroke"), Color.BLACK) else null,
            color = if (o.has("color")) parseColorSafe(o.optString("color"), Color.YELLOW) else null,
            lw = o.optDouble("lw", 3.0).toFloat(),
            alpha = o.optDouble("alpha", 1.0).toFloat().coerceIn(0f, 1f),
            pts = pts,
            animAmp = anim?.optDouble("amp", 0.0)?.toFloat() ?: 0f,
            animFreq = anim?.optDouble("freq", 0.0)?.toFloat() ?: 0f,
            repeatCount = o.optInt("count", 0),
            repeatStartX = o.optDouble("startX", 0.0).toFloat(),
            repeatStepX = o.optDouble("stepX", 0.0).toFloat(),
            repeatTemplate = templateObj?.let { parsePrimitive(it) }
        )
    }

    private fun parseColorList(arr: JSONArray?, fallback: List<Int>): List<Int> {
        if (arr == null || arr.length() == 0) return fallback
        val list = mutableListOf<Int>()
        for (i in 0 until arr.length()) {
            list.add(parseColorSafe(arr.optString(i), fallback.first()))
        }
        return list
    }

    fun parseColorSafe(raw: String?, fallback: Int): Int {
        if (raw.isNullOrBlank()) return fallback
        val s = raw.trim()
        return try {
            if (s.startsWith("rgba(") || s.startsWith("rgb(")) {
                val nums = s.substringAfter("(").substringBefore(")").split(",").map { it.trim().toFloat() }
                val r = nums.getOrElse(0) { 0f }.toInt().coerceIn(0, 255)
                val g = nums.getOrElse(1) { 0f }.toInt().coerceIn(0, 255)
                val b = nums.getOrElse(2) { 0f }.toInt().coerceIn(0, 255)
                val a = if (nums.size >= 4) (nums[3] * 255f).toInt().coerceIn(0, 255) else 255
                Color.argb(a, r, g, b)
            } else {
                Color.parseColor(s)
            }
        } catch (_: Exception) {
            fallback
        }
    }
}

object DemoStory {
    val defaultJson: String = """
{
  "meta": {
    "title": "KathaMotion Native Demo — Midnight Call",
    "fps": 30
  },
  "palettes": {
    "warm_room": {
      "sky": ["#161926", "#232a3d", "#2c344a"],
      "rimCool": "#82a6d4",
      "rimWarm": "#f5be64",
      "tint": "rgba(28,18,12,0.12)",
      "vignette": 0.34
    },
    "midnight_fog": {
      "sky": ["#060a14", "#101e2e", "#1e3645"],
      "rimCool": "#7fc5c0",
      "rimWarm": "#f4c86a",
      "tint": "rgba(12,26,38,0.18)",
      "vignette": 0.44
    }
  },
  "scenes": {
    "night_room": {
      "floorY": 860,
      "floorGrad": ["#29221d", "#14100d"],
      "bg": [
        { "type": "rect", "x": 140, "y": 170, "w": 380, "h": 290, "fill": "#0a1426", "stroke": "#3b2a1e", "lw": 10 },
        { "type": "circle", "x": 420, "y": 245, "r": 30, "fill": "#dbeafe", "alpha": 0.85 },
        { "type": "rect", "x": 1320, "y": 290, "w": 320, "h": 570, "fill": "#523626", "stroke": "#1c120b", "lw": 6 },
        { "type": "circle", "x": 1595, "y": 585, "r": 10, "fill": "#e0b052" },
        { "type": "line", "x1": 920, "y1": 0, "x2": 920, "y2": 190, "stroke": "#0b0d12", "lw": 5 },
        { "type": "poly", "pts": [[855, 250], [985, 250], [955, 190], [885, 190]], "fill": "#e8b661", "stroke": "#0b0d12", "lw": 4 },
        { "type": "glow", "x": 920, "y": 255, "r": 340, "color": "#f6c86e", "alpha": 0.26, "anim": { "prop": "alpha", "amp": 0.05, "freq": 5 } }
      ],
      "fg": [
        { "type": "rect", "x": 0, "y": 0, "w": 80, "h": 1080, "fill": "#05070c", "alpha": 0.35 }
      ]
    },
    "misty_highway": {
      "floorY": 820,
      "floorGrad": ["#1a222c", "#0a0e14"],
      "bg": [
        { "type": "circle", "x": 1520, "y": 210, "r": 58, "fill": "#e2e8f0", "alpha": 0.85 },
        { "type": "glow", "x": 1520, "y": 210, "r": 260, "color": "#94a3b8", "alpha": 0.18 },
        { "type": "poly", "pts": [[0, 820], [320, 520], [680, 820]], "fill": "#0f172a" },
        { "type": "poly", "pts": [[520, 820], [980, 470], [1480, 820]], "fill": "#131e33" },
        { "type": "repeat", "count": 6, "startX": 140, "stepX": 300, "template": { "type": "rect", "x": 0, "y": 930, "w": 130, "h": 14, "fill": "#f59e0b", "alpha": 0.7 } }
      ],
      "fg": []
    }
  },
  "actors": {
    "aditya": {
      "name": "आदित्य",
      "scale": 1.05,
      "build": "athletic",
      "hairStyle": "pompadour",
      "outfit": "blazer_casual",
      "beardStyle": "stubble",
      "skin": "#e5b08a",
      "hair": "#1e1614",
      "primary": "#243b5e",
      "secondary": "#1e293b",
      "accent": "#f8fafc",
      "shoeColor": "#1e293b",
      "eyeColor": "#ffffff",
      "irisColor": "#4a2e1b",
      "lipColor": "#bc6f60"
    },
    "meera": {
      "name": "मीरा",
      "scale": 1.0,
      "build": "feminine",
      "hairStyle": "sleek_straight",
      "outfit": "a_line_dress",
      "skin": "#ebb894",
      "hair": "#231714",
      "primary": "#b83b56",
      "secondary": "#2a1e2e",
      "accent": "#f5c663",
      "shoeColor": "#4a1d28",
      "eyeColor": "#ffffff",
      "irisColor": "#422719",
      "lipColor": "#ce616d"
    },
    "stranger": {
      "name": "अजनबी साया",
      "scale": 1.08,
      "build": "broad",
      "hairStyle": "hooded",
      "outfit": "hoodie",
      "beardStyle": "beard",
      "skin": "#a8b3be",
      "hair": "#0d1118",
      "primary": "#323b47",
      "secondary": "#1a1f26",
      "accent": "#12161c",
      "shoeColor": "#0c0e12",
      "eyeColor": "#fef2f2",
      "irisColor": "#dc2626",
      "lipColor": "#6e656a"
    }
  },
  "shots": [
    {
      "id": "s1",
      "scene": "night_room",
      "palette": "warm_room",
      "duration": 4.2,
      "transition_in": "fade",
      "camera": { "shot_type": "wide", "focus": "aditya", "zoom0": 1.0, "zoom1": 1.08, "x0": 0, "x1": 0, "y0": 0, "y1": -10, "shake": 0 },
      "speaker": "नैरेटर",
      "tts_text": "दिसंबर की उस सर्द रात साढ़े दस बजे, आदित्य के कमरे में अचानक माँ का फोन बजा।",
      "caption": "रात 10:30 बजे — आदित्य के कमरे में अचानक 'माँ' का फोन बजा।",
      "cast": [
        { "actor": "aditya", "x": 0.34, "x1": 0.36, "y": 0.81, "view": "front", "facing": 1, "motion": "phone_call", "expression": "fear", "talking": true },
        { "actor": "meera", "x": 0.66, "x1": 0.64, "y": 0.81, "view": "three_quarter", "facing": -1, "motion": "stand_gentle", "expression": "sad", "talking": false }
      ]
    },
    {
      "id": "s2",
      "scene": "misty_highway",
      "palette": "midnight_fog",
      "duration": 4.4,
      "transition_in": "dissolve",
      "camera": { "shot_type": "low_angle", "focus": "stranger", "zoom0": 1.02, "zoom1": 1.14, "x0": -12, "x1": 12, "y0": 0, "y1": -8, "shake": 2.5 },
      "speaker": "अजनबी साया",
      "tts_text": "आगे काला पहाड़ मोड़ आने वाला है... आज अमावस की रात है।",
      "caption": "काला पहाड़ मोड़ — धुंध के बीच एक अनजान साया खड़ा था।",
      "cast": [
        { "actor": "stranger", "x": 0.50, "x1": 0.52, "y": 0.80, "view": "front", "facing": 1, "motion": "point", "expression": "angry", "talking": true }
      ]
    },
    {
      "id": "s3",
      "scene": "night_room",
      "palette": "warm_room",
      "duration": 3.8,
      "transition_in": "cut",
      "camera": { "shot_type": "close", "focus": "meera", "zoom0": 1.06, "zoom1": 1.15, "x0": 0, "x1": 0, "y0": -14, "y1": -20, "shake": 0 },
      "speaker": "मीरा",
      "tts_text": "आदित्य, दरवाज़ा मत खोलना! बाहर कोई और खड़ा है।",
      "caption": "मीरा: \"आदित्य, दरवाज़ा मत खोलना! बाहर कोई और खड़ा है।\"",
      "cast": [
        { "actor": "aditya", "x": 0.38, "x1": 0.39, "y": 0.81, "view": "front", "facing": 1, "motion": "stand_gentle", "expression": "shock", "talking": false },
        { "actor": "meera", "x": 0.60, "x1": 0.58, "y": 0.81, "view": "front", "facing": -1, "motion": "point", "expression": "fear", "talking": true }
      ]
    }
  ]
}
""".trimIndent()
}
