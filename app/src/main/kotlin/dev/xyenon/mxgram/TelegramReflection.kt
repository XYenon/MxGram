package dev.xyenon.mxgram

import android.content.Context
import java.lang.reflect.Field
import java.lang.reflect.Method

internal fun getApplicationContext(): Context? =
    try {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val currentApplicationMethod = activityThreadClass.getMethod("currentApplication")
        currentApplicationMethod.invoke(null) as? Context
    } catch (_: Throwable) {
        null
    }

internal fun getStaticIntFieldValue(
    type: Class<*>,
    name: String,
    fallback: Int,
): Int =
    try {
        val field = type.getDeclaredField(name)
        field.isAccessible = true
        field.getInt(null)
    } catch (_: Throwable) {
        fallback
    }

internal fun resolveTelegramDrawable(
    classLoader: ClassLoader?,
    drawableName: String,
    fallback: Int = 0,
    context: Context? = null,
): Int {
    val targetContext = context ?: getApplicationContext()
    if (targetContext != null) {
        try {
            val id = targetContext.resources.getIdentifier(drawableName, "drawable", targetContext.packageName)
            if (id != 0) return id
        } catch (_: Throwable) {
        }
    }
    if (classLoader != null) {
        try {
            val drawableClass = Class.forName("org.telegram.messenger.R\$drawable", false, classLoader)
            val field = drawableClass.getDeclaredField(drawableName)
            field.isAccessible = true
            val id = field.getInt(null)
            if (id != 0) return id
        } catch (_: Throwable) {
        }
    }
    if (fallback == 0) {
        if (drawableName == "msg_gallery") return 0x7f0805a7
        if (drawableName == "msg_forward_replace") return 0x7f0805a6
        if (drawableName == "popup_fixed_alert4") return 0x7f080737
    }
    return fallback
}

@Throws(Exception::class)
internal fun invokeStaticBoolean(
    type: Class<*>,
    name: String,
    args: Array<Any?>?,
): Boolean {
    val result = invokeStaticBooleanOrNull(type, name, args)
    return result == true
}

@Throws(Exception::class)
internal fun invokeStaticBooleanOrNull(
    type: Class<*>,
    name: String,
    args: Array<Any?>?,
): Boolean? {
    val paramCount = args?.size ?: 0
    for (method in type.declaredMethods) {
        if (method.name != name || method.parameterCount != paramCount) {
            continue
        }
        if (!method.parameterTypes.indices.all { index ->
                isInvocationCompatible(method.parameterTypes[index], args?.get(index))
            }
        ) {
            continue
        }
        // Disambiguate ChatObject.canManageTopic overloads: we want the one that takes a topic
        // object (not a long topicId).
        if (name == "canManageTopic" && paramCount == 3 && method.parameterTypes[2] == java.lang.Long.TYPE) {
            continue
        }
        method.isAccessible = true
        val result = method.invoke(null, *(args ?: emptyArray<Any?>()))
        if (result is Boolean) {
            return result
        }
    }
    return null
}

private fun isInvocationCompatible(
    parameterType: Class<*>,
    argument: Any?,
): Boolean {
    if (argument == null) {
        return !parameterType.isPrimitive
    }
    if (!parameterType.isPrimitive) {
        return parameterType.isInstance(argument)
    }
    val boxedType =
        when (parameterType) {
            java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
            java.lang.Byte.TYPE -> java.lang.Byte::class.java
            java.lang.Character.TYPE -> java.lang.Character::class.java
            java.lang.Short.TYPE -> java.lang.Short::class.java
            java.lang.Integer.TYPE -> java.lang.Integer::class.java
            java.lang.Long.TYPE -> java.lang.Long::class.java
            java.lang.Float.TYPE -> java.lang.Float::class.java
            java.lang.Double.TYPE -> java.lang.Double::class.java
            else -> return false
        }
    return boxedType.isInstance(argument)
}

@Throws(NoSuchFieldException::class)
internal fun findField(
    type: Class<*>,
    vararg names: String,
): Field {
    for (name in names) {
        var current: Class<*>? = type
        while (current != null) {
            try {
                val field = current.getDeclaredField(name)
                field.isAccessible = true
                return field
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
    }
    throw NoSuchFieldException(type.name + '#' + names.joinToString("/"))
}

internal fun findFieldOrNull(
    type: Class<*>,
    vararg names: String,
): Field? =
    try {
        findField(type, *names)
    } catch (_: Throwable) {
        null
    }

internal fun findFieldByTypeOrNull(
    type: Class<*>,
    fieldType: Class<*>,
): Field? {
    var current: Class<*>? = type
    while (current != null) {
        for (field in current.declaredFields) {
            if (fieldType.isAssignableFrom(field.type)) {
                field.isAccessible = true
                return field
            }
        }
        current = current.superclass
    }
    return null
}

/**
 * Picks a declared method by name when Telegram ships multiple arities across releases.
 * When several arities match, the highest parameter count wins (e.g. 5 over 4, 19 over 18).
 * Verified against Telegram Android 12.9.2 (6991).
 */
internal fun findDeclaredMethodByNameAndArity(
    type: Class<*>,
    name: String,
    vararg arities: Int,
): Method? {
    if (arities.isEmpty()) {
        return null
    }
    val allowed = arities.toSet()
    return type.declaredMethods
        .filter { method -> method.name == name && method.parameterCount in allowed }
        .maxByOrNull { it.parameterCount }
        ?.also { it.isAccessible = true }
}

internal fun findDeclaredMethodByPredicate(
    type: Class<*>,
    predicate: (Method) -> Boolean,
): Method? = type.declaredMethods.singleOrNull(predicate)?.also { it.isAccessible = true }

@Throws(NoSuchMethodException::class)
internal fun findMethod(
    type: Class<*>,
    name: String,
    vararg parameterTypes: Class<*>,
): Method {
    var current: Class<*>? = type
    while (current != null) {
        try {
            val method = current.getDeclaredMethod(name, *parameterTypes)
            method.isAccessible = true
            return method
        } catch (_: NoSuchMethodException) {
            current = current.superclass
        }
    }
    throw NoSuchMethodException(type.name + '#' + name)
}

internal fun findMethodOrNull(
    type: Class<*>,
    name: String,
    vararg parameterTypes: Class<*>,
): Method? =
    try {
        findMethod(type, name, *parameterTypes)
    } catch (_: Throwable) {
        null
    }

internal fun findClassOrNull(
    name: String,
    classLoader: ClassLoader?,
): Class<*>? {
    if (classLoader == null) return null
    return try {
        Class.forName(name, false, classLoader)
    } catch (_: Throwable) {
        null
    }
}

internal fun findMethodByNamesOrNull(
    type: Class<*>,
    vararg names: String,
): Method? {
    for (name in names) {
        val m = findMethodOrNull(type, name)
        if (m != null) return m
    }
    return null
}

/** R8 may reorder primitive parameters, so locate the boolean delete-task flag by type. */
internal fun disarmSelfDestructDeleteTask(args: Array<Any?>?) {
    if (args == null) {
        return
    }
    val deleteTaskIndex = args.indexOfFirst { it is Boolean }
    if (deleteTaskIndex >= 0 && args[deleteTaskIndex] == true) {
        args[deleteTaskIndex] = false
    }
}

/** markMessageAsRead(long dialogId, int ttl, long randomId) after R8 parameter reordering. */
internal fun disarmSecretChatDeleteTask(args: Array<Any?>?) {
    if (args == null) {
        return
    }
    val ttlIndex = args.indexOfFirst { it is Int }
    if (ttlIndex < 0) {
        return
    }
    val ttl = args[ttlIndex] as Int
    if (ttl > 0) {
        args[ttlIndex] = Int.MIN_VALUE
    }
}

/**
 * Rebuilds a method's argument array from values grouped by parameter type. R8 keeps the
 * relative order within one primitive type when it reorders parameters.
 */
internal fun buildArgsForMethod(
    method: Method,
    longs: List<Long> = emptyList(),
    ints: List<Int> = emptyList(),
    booleans: List<Boolean> = emptyList(),
    objects: List<Any?> = emptyList(),
): Array<Any?> {
    var longIndex = 0
    var intIndex = 0
    var booleanIndex = 0
    var objectIndex = 0
    return method.parameterTypes
        .map { type ->
            when (type) {
                java.lang.Long.TYPE -> longs[longIndex++]
                java.lang.Integer.TYPE -> ints[intIndex++]
                java.lang.Boolean.TYPE -> booleans[booleanIndex++]
                else -> objects[objectIndex++]
            }
        }.toTypedArray()
}
