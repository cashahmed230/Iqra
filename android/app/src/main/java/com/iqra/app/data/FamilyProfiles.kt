package com.iqra.app.data

import org.json.JSONObject

/**
 * حسابات عائلية بنفس الجيميل (1.0.74): حساب أساسي واحد على
 * الجيميل، وحسابات إضافية لأشخاص العيلة كل واحد باسمه وجواهره
 * وموضعه وترتيبه، والتبديل بينهم من الإعدادات من غير تسجيل
 * خروج جوجل. الصلاحية والحد من الأدمن، والخادم هو المرجع:
 * القسم ما يظهرش أصلًا إلا لو الصلاحية مفعّلة أو فيه حسابات
 * إضافية موجودة فعلًا.
 */
data class FamilyProfile(
  val username: String = "",
  val email: String = "",
  val displayName: String = "",
  val avatarUrl: String? = null,
  val userId: Long = 0,
  val isMain: Boolean = false,
  val current: Boolean = false,
) {
  val shownName: String
    get() = displayName.ifBlank { username.substringBefore("@") }
      .ifBlank { "حساب" }
}

data class FamilyProfilesState(
  val enabled: Boolean = false,
  val limit: Int = 1,
  val currentUsername: String = "",
  val profiles: List<FamilyProfile> = emptyList(),
) {
  /** القسم يظهر بس لو الصلاحية مفعّلة أو فيه حساب إضافي موجود. */
  val visible: Boolean
    get() = enabled || profiles.size > 1

  /** لسه فيه مكان لشخص جديد تحت الحد اللي الأدمن حاطه. */
  val canAdd: Boolean
    get() = enabled && limit > 1 && profiles.size < limit
}

/**
 * رد GET /api/family-profiles:
 * {enabled, limit, current, profiles:[{username, email,
 * display_name, avatar_url, user_id, is_main, current}]}
 * current ممكن يبقى اسم مستخدم أو كائن الحساب الحالي نفسه،
 * فبنقبل الصيغتين.
 */
fun parseFamilyProfiles(json: JSONObject): FamilyProfilesState {
  val currentRaw = json.opt("current")
  val currentUsername = when (currentRaw) {
    is JSONObject -> currentRaw.strOf("username")
    is String -> currentRaw
    else -> json.strOf("current_username")
  }
  val profiles = json.items("profiles", "family_profiles", "accounts")
    .map { o ->
      val username = o.strOf("username")
      FamilyProfile(
        username = username,
        email = o.strOf("email"),
        displayName = o.strOf("display_name", "name"),
        avatarUrl = o.strOf("avatar_url", "avatarUrl").ifBlank { null },
        userId = o.longOf("user_id"),
        isMain = o.boolOf("is_main", "main"),
        current = o.boolOf("current", "is_current") ||
          (currentUsername.isNotBlank() && username == currentUsername),
      )
    }
    .filter { it.username.isNotBlank() }
  return FamilyProfilesState(
    enabled = json.boolOf("enabled", "family_profile_enabled", "family_profiles_enabled"),
    limit = json.intOf("limit", "family_profile_limit", "family_profiles_limit", default = 1)
      .coerceIn(1, 4),
    currentUsername = currentUsername.ifBlank {
      profiles.firstOrNull { it.current }?.username.orEmpty()
    },
    profiles = profiles,
  )
}
