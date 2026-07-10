package com.example.petapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 单个桌宠状态：一张精灵图 + 切割/播放参数。
 *
 * @param name 状态名（如 idle / walk）
 * @param imagePath 精灵图在内部存储的绝对路径
 * @param rows 行数
 * @param cols 列数
 * @param fps 帧率
 * @param removeBg 是否抠背景
 * @param tolerance 抠色容差
 */
data class PetState(
    val name: String,
    val imagePath: String,
    val rows: Int,
    val cols: Int,
    val fps: Int,
    val removeBg: Boolean,
    val tolerance: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("imagePath", imagePath)
        put("rows", rows)
        put("cols", cols)
        put("fps", fps)
        put("removeBg", removeBg)
        put("tolerance", tolerance)
    }

    companion object {
        fun fromJson(o: JSONObject): PetState = PetState(
            name = o.optString("name", "状态"),
            imagePath = o.optString("imagePath", ""),
            rows = o.optInt("rows", 2),
            cols = o.optInt("cols", 6),
            fps = o.optInt("fps", 10),
            removeBg = o.optBoolean("removeBg", true),
            tolerance = o.optInt("tolerance", 40)
        )
    }
}

/**
 * 多状态持久化存储。状态列表以 JSON 存入 SharedPreferences，
 * 供 MainActivity 编辑、PetOverlayService 读取。
 */
object PetStateStore {

    private const val PREF = "pet_states"
    private const val KEY_LIST = "states_json"

    fun load(context: Context): MutableList<PetState> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_LIST, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<PetState>()
            for (i in 0 until arr.length()) {
                list.add(PetState.fromJson(arr.getJSONObject(i)))
            }
            list
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, states: List<PetState>) {
        val arr = JSONArray()
        states.forEach { arr.put(it.toJson()) }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, arr.toString())
            .apply()
    }
}
