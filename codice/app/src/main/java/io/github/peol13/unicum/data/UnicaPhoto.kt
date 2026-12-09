package io.github.peol13.unicum.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Foto di un piatto → alimenti e grammi, **senza scrivere niente**: le voci finiscono nel dialog del pasto, dove si
 * controllano e si salvano come gli altri alimenti. Una sola chiamata al modello (`mode = "pasto"`), gli alimenti si
 * cercano sul telefono ([UnicaTools.foodsOf]). Usata dall'icona nella ricerca degli alimenti e da "Aggiungi pasto con
 * AI": consumano lo stesso contatore di foto ([UnicaQuota]).
 */
object UnicaPhoto {
    /** [foods] = alimento e grammi stimati; [missing] = nomi che il modello ha visto ma che non si trovano. */
    class Result(val foods: List<Pair<Food, Int>>, val missing: List<String>, val note: String?, val model: String = "")

    /** [hint] = quello che l'utente ha scritto accanto alla foto (facoltativo, es. "pasta 120 g"). */
    suspend fun recognize(context: Context, image: ByteArray, hint: String = ""): Result {
        val body = JSONObject()
            .put("mode", "pasto")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", hint.trim())))
            .put("context", "Oggi è ${java.time.LocalDate.now()}, sono le ${MealTime.format(MealTime.now())}.")
            .put("image", Base64.encodeToString(image, Base64.NO_WRAP))
        val res = AccountStore.aiRequest(body)
        UnicaQuota.spend(context, UnicaQuota.Kind.PHOTO)
        UnicaStore.addNeurons(context, res.optJSONObject("usage")?.optDouble("neurons", 0.0) ?: 0.0)
        val parsed = UnicaLogic.parseMeal(res.optString("text"))
        val model = res.optString("model").let { if (it.contains("mistral")) "mistral" else it.substringAfterLast('/') }
        if (parsed == null || parsed.voci.isEmpty()) return Result(emptyList(), emptyList(), parsed?.nota?.ifBlank { null }, model)
        val (found, missing) = withContext(Dispatchers.Default) { UnicaTools.foodsOf(context, parsed) }
        return Result(found, missing, parsed.nota.ifBlank { null }, model)
    }
}
