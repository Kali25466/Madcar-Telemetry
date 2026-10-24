package com.olzhasstik.madplus.account

import androidx.room.TypeConverter

class AccountConverters {
    @TypeConverter
    fun roleToString(role: AccountRole): String = role.value

    @TypeConverter
    fun stringToRole(value: String): AccountRole = AccountRole.fromValue(value)
}
