package com.team.anxiang.policy

import com.team.anxiang.data.PolicyResolver
import com.team.anxiang.data.VersionedPolicy
import com.team.anxiang.data.model.FieldType
import com.team.anxiang.data.model.ShareContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

const val CURRENT_POLICY_VERSION = "s5-draft-3"

data class CombinationRule(val id: String, val fieldTypes: List<FieldType>, val objectTypes: Set<String>, val reason: String)

data class SharePolicyProfile(
    val id: String,
    val title: String,
    val match: Map<String, String>,
    val mustHide: Set<FieldType>,
    val preferRetain: Set<FieldType>,
    val requireReview: Set<FieldType>,
    val reason: String,
    val combinations: List<CombinationRule> = emptyList(),
)
data class SelectedSharePolicy(val version: String, val profile: SharePolicyProfile)

/** Missing context values are never substituted with a presumed platform or audience. */
fun selectShareProfile(profiles: List<SharePolicyProfile>, fallback: SharePolicyProfile, context: ShareContext): SharePolicyProfile {
    if (context.audience.isNullOrBlank() || context.visibility.isNullOrBlank()) return fallback
    val values = mapOf("platform" to context.platform, "audience" to context.audience, "visibility" to context.visibility)
    return profiles.filter { profile -> profile.match.isNotEmpty() && profile.match.all { (key, value) -> values[key] == value } }
        .singleOrNull() ?: fallback
}

/** Uses Android's bundled JSON parser. Parsing is verified on an Android device, not mocked on the JVM. */
class JsonSharePolicyResolver(private val load: suspend () -> String) : PolicyResolver {
    private data class Catalog(val version: String, val fallback: SharePolicyProfile, val profiles: List<SharePolicyProfile>)
    private val mutex = Mutex()
    private var catalog: Catalog? = null

    override suspend fun resolve(context: ShareContext): VersionedPolicy {
        val config = mutex.withLock {
            catalog ?: parseCatalog(load()).also { catalog = it }
        }
        require(context.policyVersion == config.version) { "Policy version mismatch" }
        val selected = selectShareProfile(config.profiles, config.fallback, context)
        val json = JSONObject().put("version", config.version).put("profile", encode(selected)).toString()
        return VersionedPolicy(config.version, json)
    }

    private fun parseCatalog(raw: String): Catalog {
        val json = JSONObject(raw)
        require(json.getInt("schemaVersion") == 1) { "Unsupported policy schema" }
        val version = json.getString("version").also { require(it.isNotBlank()) }
        val fallback = parseProfile(json.getJSONObject("fallback"))
        require(fallback.match.isEmpty()) { "Fallback must not require a context match" }
        val array = json.getJSONArray("profiles")
        val profiles = (0 until array.length()).map { parseProfile(array.getJSONObject(it)) }
        require(profiles.all { it.match.isNotEmpty() }) { "Profile requires explicit matching conditions" }
        require((profiles.map { it.id } + fallback.id).distinct().size == profiles.size + 1) { "Duplicate policy IDs" }
        return Catalog(version, fallback, profiles)
    }

    companion object {
        fun decode(policy: VersionedPolicy): SelectedSharePolicy {
            val json = JSONObject(policy.json)
            require(json.getString("version") == policy.version) { "Policy payload version mismatch" }
            return SelectedSharePolicy(policy.version, parseProfile(json.getJSONObject("profile")))
        }

        private fun parseProfile(json: JSONObject): SharePolicyProfile {
            val matchJson = json.getJSONObject("match")
            val match = matchJson.keys().asSequence().associateWith { key ->
                require(key in setOf("platform", "audience", "visibility")) { "Unknown context key" }
                matchJson.getString(key).also { require(it.isNotBlank()) }
            }
            fun types(key: String): Set<FieldType> {
                val array = json.getJSONArray(key)
                return (0 until array.length()).map { FieldType.valueOf(array.getString(it)) }.toSet()
            }
            val hidden = types("mustHide")
            val retained = types("preferRetain")
            require(hidden.intersect(retained).isEmpty()) { "Conflicting hide/retain policy" }
            require(FieldType.UNKNOWN !in hidden) { "Unknown fields require review" }
            val rulesJson = json.getJSONArray("combinations")
            val rules = (0 until rulesJson.length()).map { index ->
                val rule = rulesJson.getJSONObject(index)
                val typeArray = rule.getJSONArray("fieldTypes")
                val fieldTypes = (0 until typeArray.length()).map { FieldType.valueOf(typeArray.getString(it)) }
                require(fieldTypes.size in 2..4 && fieldTypes.distinct().size == fieldTypes.size && FieldType.UNKNOWN !in fieldTypes) { "Invalid combination fields" }
                val objectArray = rule.getJSONArray("objectTypes")
                val objectTypes = (0 until objectArray.length()).map { objectArray.getString(it) }.toSet()
                require(objectTypes.isNotEmpty() && objectTypes.all { it in setOf("RECIPIENT", "SENDER", "ORDER", "SERVICE_POINT") }) { "Invalid combination object types" }
                CombinationRule(rule.getString("id").also { require(it.isNotBlank()) }, fieldTypes, objectTypes,
                    rule.getString("reason").also { require(it.isNotBlank()) })
            }
            require(rules.map { it.id }.distinct().size == rules.size) { "Duplicate combination IDs" }
            return SharePolicyProfile(json.getString("id").also { require(it.isNotBlank()) },
                json.getString("title").also { require(it.isNotBlank()) }, match, hidden, retained,
                types("requireReview"), json.getString("reason").also { require(it.isNotBlank()) }, rules)
        }

        private fun encode(profile: SharePolicyProfile) = JSONObject()
            .put("id", profile.id).put("title", profile.title).put("match", JSONObject(profile.match))
            .put("mustHide", JSONArray(profile.mustHide.map { it.name }.sorted()))
            .put("preferRetain", JSONArray(profile.preferRetain.map { it.name }.sorted()))
            .put("requireReview", JSONArray(profile.requireReview.map { it.name }.sorted()))
            .put("reason", profile.reason)
            .put("combinations", JSONArray(profile.combinations.map { rule -> JSONObject()
                .put("id", rule.id).put("fieldTypes", JSONArray(rule.fieldTypes.map { it.name }))
                .put("objectTypes", JSONArray(rule.objectTypes.sorted())).put("reason", rule.reason) }))
    }
}
