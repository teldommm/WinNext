package com.winlator.cmod.core

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.winlator.cmod.contentdialog.DriverRepo
import org.json.JSONArray
import java.util.regex.Pattern

/** User overrides for component, driver, control profile and artwork sources. */
object RemoteSources {
    const val KEY_CONTENTS_URL = "downloadable_contents_url"
    const val KEY_DRIVER_REPOS = "custom_driver_repos"
    const val KEY_INPUT_CONTROLS = "svc_input_controls_url"
    const val KEY_STEAMGRID = "svc_steamgriddb_url"
    const val KEY_GAMESDB_SEARCH = "svc_thegamesdb_search_url"
    const val KEY_GAMESDB_CDN = "svc_thegamesdb_cdn_url"
    const val KEY_STEAMGRID_API_KEY = "custom_api_key"
    const val DEFAULT_CONTENTS_URL = "https://raw.githubusercontent.com/teldommm/Winlator-Contents/main/contents.json"
    const val DEFAULT_INPUT_CONTROLS = "https://raw.githubusercontent.com/brunodev85/winlator/main/input_controls/"
    const val DEFAULT_STEAMGRID = "https://www.steamgriddb.com/api/v2/"
    const val DEFAULT_GAMESDB_SEARCH = "https://thegamesdb.net/search.php?name={query}&platform_id%5B%5D=1"
    const val DEFAULT_GAMESDB_CDN = "https://cdn.thegamesdb.net/images/original/"
    const val DEFAULT_STEAMGRID_API_KEY = "0324c52513634547a7b32d6d323635d0"
    const val QUERY_PLACEHOLDER = "{query}"

    private val githubRepoUrl = Pattern.compile(
        """^(?:https?://)?(?:www\.)?github\.com/([\w.-]+)/([\w.-]+?)(?:\.git)?(?:[/?#].*)?$""",
        Pattern.CASE_INSENSITIVE,
    )
    private val ownerRepo = Pattern.compile("""^([\w.-]+)/([\w.-]+)$""")
    private val apiRepoName = Pattern.compile("""/repos/([\w.-]+)/([\w.-]+)""")
    private val artworkKeys = arrayOf(KEY_STEAMGRID_API_KEY, KEY_STEAMGRID, KEY_GAMESDB_SEARCH, KEY_GAMESDB_CDN)

    private fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun saved(preferences: SharedPreferences, key: String): String? =
        preferences.getString(key, null)?.trim { it <= ' ' }?.takeIf(String::isNotEmpty)

    @JvmStatic
    fun get(context: Context, key: String, fallback: String?): String? = saved(prefs(context), key) ?: fallback

    @JvmStatic
    @JvmName("getWithDefault")
    fun get(context: Context, key: String, fallback: String): String = saved(prefs(context), key) ?: fallback

    @JvmStatic
    fun set(context: Context, key: String, value: String?, fallback: String?) {
        val clean = value.orEmpty().trim { it <= ' ' }
        val editor = prefs(context).edit()
        if (clean.isEmpty() || clean == fallback) editor.remove(key)
        else editor.putString(key, clean)
        editor.apply()
    }

    private fun withTrailingSlash(url: String): String = if (url.endsWith('/')) url else "$url/"

    @JvmStatic
    fun contentsUrl(context: Context): String = get(context, KEY_CONTENTS_URL, DEFAULT_CONTENTS_URL)

    @JvmStatic
    fun inputControlsUrl(context: Context, fileName: String?): String =
        withTrailingSlash(get(context, KEY_INPUT_CONTROLS, DEFAULT_INPUT_CONTROLS)) + fileName

    @JvmStatic
    fun steamGridBase(context: Context): String = withTrailingSlash(get(context, KEY_STEAMGRID, DEFAULT_STEAMGRID))

    @JvmStatic
    fun gamesDbSearchUrl(context: Context, encodedQuery: String): String {
        val template = get(context, KEY_GAMESDB_SEARCH, DEFAULT_GAMESDB_SEARCH)
        val valid = if (QUERY_PLACEHOLDER in template) template else DEFAULT_GAMESDB_SEARCH
        return valid.replace(QUERY_PLACEHOLDER, encodedQuery)
    }

    @JvmStatic
    fun gamesDbCdn(context: Context): String = withTrailingSlash(get(context, KEY_GAMESDB_CDN, DEFAULT_GAMESDB_CDN))

    @JvmStatic
    fun steamGridApiKey(context: Context): String = get(context, KEY_STEAMGRID_API_KEY, DEFAULT_STEAMGRID_API_KEY)

    @JvmStatic
    fun hasArtworkOverrides(context: Context): Boolean {
        val preferences = prefs(context)
        return artworkKeys.any { saved(preferences, it) != null }
    }

    @JvmStatic
    fun resetArtwork(context: Context) {
        val editor = prefs(context).edit()
        for (key in artworkKeys) editor.remove(key)
        editor.apply()
    }

    @JvmStatic
    fun defaultDriverRepos(): List<DriverRepo> = arrayListOf(
        DriverRepo("StevenMXZ Turnip Drivers", "https://api.github.com/repos/StevenMXZ/freedreno_turnip-CI/releases"),
        DriverRepo("Whitebelyash Drivers", "https://api.github.com/repos/whitebelyash/AdrenoToolsDrivers/releases"),
    )

    @JvmStatic
    fun driverRepos(context: Context): List<DriverRepo> {
        val value = prefs(context).getString(KEY_DRIVER_REPOS, "").orEmpty()
        if (value.trim { it <= ' ' }.isEmpty()) return defaultDriverRepos()
        return try {
            val array = JSONArray(value)
            val result = ArrayList<DriverRepo>()
            for (index in 0 until array.length()) {
                val repo = DriverRepo.fromJson(array.getJSONObject(index))
                if (repo.apiUrl.trim { it <= ' ' }.isNotEmpty()) result.add(repo)
            }
            result
        } catch (_: Exception) {
            defaultDriverRepos()
        }
    }

    @JvmStatic
    fun saveDriverRepos(context: Context, repos: List<DriverRepo>) {
        val editor = prefs(context).edit()
        val defaults = defaultDriverRepos()
        if (repos.size == defaults.size && repos.indices.all { index ->
                repos[index].name == defaults[index].name && repos[index].apiUrl == defaults[index].apiUrl
            }
        ) {
            editor.remove(KEY_DRIVER_REPOS)
        } else {
            try {
                val array = JSONArray()
                repos.forEach { array.put(it.toJson()) }
                editor.putString(KEY_DRIVER_REPOS, array.toString())
            } catch (_: Exception) {
                return
            }
        }
        editor.apply()
    }

    @JvmStatic
    fun normalizeDriverRepoUrl(input: String?): String {
        val text = input.orEmpty().trim { it <= ' ' }
        val web = githubRepoUrl.matcher(text)
        if (web.matches()) return apiReleases(web.group(1).orEmpty(), web.group(2).orEmpty())
        val short = ownerRepo.matcher(text)
        return if (short.matches()) apiReleases(short.group(1).orEmpty(), short.group(2).orEmpty()) else text
    }

    @JvmStatic
    fun suggestRepoName(apiUrl: String?): String {
        val match = apiRepoName.matcher(apiUrl.orEmpty())
        return if (match.find()) match.group(2) else "Custom repository"
    }

    private fun apiReleases(owner: String, repo: String): String = "https://api.github.com/repos/$owner/$repo/releases"

    @JvmStatic
    fun dropLegacyKeys(context: Context) {
        prefs(context).edit()
            .remove("svc_proton_manifest_url")
            .remove("svc_proton_manifest_cache_url")
            .remove("svc_proton_manifest_cache_body")
            .apply()
    }
}
