package com.aiko.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    // ---------- Personnalise ton IA ici ----------
    private val nom = "Aïko"
    private val personnalite =
        "Tu t'appelles Aïko, l'assistant personnel de l'utilisateur. " +
            "Tu réponds en français, de façon claire, chaleureuse et concise. " +
            "Si tu ne sais pas, tu le dis honnêtement."
    private val modeleParDefaut = "gemini-3.8-flash"
    // ---------------------------------------------

    private val prefs by lazy { getSharedPreferences("aiko", MODE_PRIVATE) }
    private var messages = JSONArray()
    private var enCours = false

    private lateinit var chat: TextView
    private lateinit var scroll: ScrollView
    private lateinit var champ: EditText
    private lateinit var envoyer: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        messages = try { JSONArray(prefs.getString("memoire", "[]")) } catch (e: Exception) { JSONArray() }
        construireInterface()
        afficherHistorique()
        if (prefs.getString("cle", "").isNullOrBlank()) demanderCle()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun construireInterface() {
        val racine = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(12), dp(36), dp(12), dp(12))
        }

        val barre = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val titre = TextView(this).apply {
            text = nom
            textSize = 22f
            setTextColor(Color.parseColor("#4527A0"))
        }
        barre.addView(titre, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val btnCle = Button(this).apply { text = "Clé"; setOnClickListener { demanderCle() } }
        val btnReset = Button(this).apply { text = "Effacer"; setOnClickListener { effacer() } }
        barre.addView(btnCle)
        barre.addView(btnReset)
        racine.addView(barre)

        chat = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.parseColor("#212121"))
            setTextIsSelectable(true)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        scroll = ScrollView(this).apply { addView(chat) }
        racine.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bas = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        champ = EditText(this).apply {
            hint = "Écris à $nom…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 4
        }
        envoyer = Button(this).apply { text = "Envoyer"; setOnClickListener { envoyerMessage() } }
        bas.addView(champ, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bas.addView(envoyer)
        racine.addView(bas)

        setContentView(racine)
    }

    private fun afficherHistorique() {
        chat.text = ""
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val auteur = if (m.getString("role") == "user") "Toi" else nom
            chat.append("$auteur : ${m.getString("content")}\n\n")
        }
        defiler()
    }

    private fun defiler() = scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }

    private fun sauvegarder() = prefs.edit().putString("memoire", messages.toString()).apply()

    private fun effacer() {
        messages = JSONArray()
        sauvegarder()
        afficherHistorique()
    }

    private fun demanderCle() {
        val cle = EditText(this).apply {
            hint = "Clé API Google (AIza...)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("cle", ""))
        }
        val mod = EditText(this).apply {
            hint = "Modèle (ex : $modeleParDefaut)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString("modele", modeleParDefaut))
        }
        val boite = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(cle)
            addView(mod)
        }
        AlertDialog.Builder(this)
            .setTitle("Réglages")
            .setMessage("Clé gratuite : aistudio.google.com → Get API key. Elle reste sur ce téléphone.")
            .setView(boite)
            .setPositiveButton("Enregistrer") { _, _ ->
                prefs.edit()
                    .putString("cle", cle.text.toString().trim())
                    .putString("modele", mod.text.toString().trim().ifBlank { modeleParDefaut })
                    .apply()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun envoyerMessage() {
        val texte = champ.text.toString().trim()
        if (texte.isEmpty() || enCours) return
        val cle = prefs.getString("cle", "").orEmpty()
        if (cle.isBlank()) { demanderCle(); return }

        champ.setText("")
        messages.put(JSONObject().put("role", "user").put("content", texte))
        chat.append("Toi : $texte\n\n")
        chat.append("$nom écrit…\n\n")
        defiler()
        enCours = true
        envoyer.isEnabled = false

        thread {
            val resultat = try { Result.success(appelerApi(cle)) } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                enCours = false
                envoyer.isEnabled = true
                resultat.onSuccess { reponse ->
                    messages.put(JSONObject().put("role", "assistant").put("content", reponse))
                    sauvegarder()
                }.onFailure { e ->
                    messages.remove(messages.length() - 1)
                    sauvegarder()
                    chat.append("⚠️ ${e.message}\n\n")
                }
                if (resultat.isSuccess) afficherHistorique() else defiler()
            }
        }
    }

    private fun appelerApi(cle: String): String {
        val modele = prefs.getString("modele", modeleParDefaut).orEmpty().ifBlank { modeleParDefaut }

        val contenu = JSONArray()
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val role = if (m.getString("role") == "user") "user" else "model"
            contenu.put(
                JSONObject().put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", m.getString("content"))))
            )
        }
        val corps = JSONObject()
            .put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", personnalite)))
            )
            .put("contents", contenu)
            .toString()

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modele:generateContent"
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("x-goog-api-key", cle)
            conn.setRequestProperty("content-type", "application/json")
            conn.outputStream.use { it.write(corps.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val flux = if (code in 200..299) conn.inputStream else conn.errorStream
            val texte = flux?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw RuntimeException("Erreur API ($code) : $texte")

            val candidats = JSONObject(texte).optJSONArray("candidates")
            if (candidats == null || candidats.length() == 0) {
                throw RuntimeException("Réponse vide ou bloquée : $texte")
            }
            val parties = candidats.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
                ?: throw RuntimeException("Réponse sans texte : $texte")
            val sb = StringBuilder()
            for (i in 0 until parties.length()) sb.append(parties.getJSONObject(i).optString("text"))
            return sb.toString()
        } finally {
            conn.disconnect()
        }
    }
}
