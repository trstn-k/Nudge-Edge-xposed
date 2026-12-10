package com.nudge.edge.xposed

import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Reflection for hooks inside SystemUI. Nothing here throws: a missing class, method or field is `null`, and the
 * caller turns that into "feature not supported on this ROM" instead of a crash. Every lookup takes several names,
 * so AOSP renames across Android versions can be listed as fallbacks (first match wins).
 */
internal object HookReflect {

    fun findClass(loader: ClassLoader, vararg names: String): Class<*>? {
        for (name in names) {
            try {
                return Class.forName(name, false, loader)
            } catch (_: Throwable) {
            }
        }
        return null
    }

    /** A field declared on [start] or one of its superclasses, made accessible. */
    fun field(start: Class<*>?, vararg names: String): Field? {
        for (name in names) {
            var c: Class<*>? = start
            while (c != null) {
                try {
                    return c.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: Throwable) {
                }
                c = c.superclass
            }
        }
        return null
    }

    /** Like [field], but only accepts a field whose type is [type] (or a subclass of it). */
    fun typedField(start: Class<*>?, type: Class<*>, vararg names: String): Field? {
        for (name in names) {
            val f = field(start, name) ?: continue
            if (type.isAssignableFrom(f.type)) return f
        }
        return null
    }

    /** First field (own class first, then superclasses) whose type is [type] or a subclass of it. */
    fun fieldOfType(start: Class<*>?, type: Class<*>): Field? {
        var c: Class<*>? = start
        while (c != null) {
            try {
                c.declaredFields.firstOrNull { type.isAssignableFrom(it.type) }?.let {
                    it.isAccessible = true
                    return it
                }
            } catch (_: Throwable) {
            }
            c = c.superclass
        }
        return null
    }

    /**
     * A method declared on [cls] itself (not inherited: hooking an inherited one would hook every other subclass
     * too) with one of [names] and exactly these parameter types.
     */
    fun declaredMethod(cls: Class<*>?, names: Array<String>, vararg params: Class<*>): Method? {
        if (cls == null) return null
        for (name in names) {
            try {
                return cls.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    /** Collects what a feature could not find, for the debug log and the status shown in the app. */
    class Missing {
        val required = ArrayList<String>()
        val optional = ArrayList<String>()

        fun <T> need(label: String, value: T?): T? {
            if (value == null) required += label
            return value
        }

        fun <T> want(label: String, value: T?): T? {
            if (value == null) optional += label
            return value
        }
    }
}
