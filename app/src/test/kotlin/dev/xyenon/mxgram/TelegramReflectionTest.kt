package dev.xyenon.mxgram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramReflectionTest {
    @Test
    fun chatLookup_prefersBoxedIdOverLinkedForumLookup() {
        val method = TelegramObfuscationResolver.resolveMessagesControllerGetChatMethod(ReorderedMethodTargets::class.java)
        assertEquals("lookup", method?.name)
    }

    @Test
    fun deleteHook_rejectsUnidentifiedMethodsWithMatchingSignatures() {
        assertThrows(NoSuchMethodException::class.java) {
            TelegramObfuscationResolver.resolveDoDeleteShowOnceTaskMethod(ReorderedMethodTargets::class.java)
        }
    }

    @Test
    fun contentRead_distinguishesReorderedInputChannelFromDateRangeDeletion() {
        val method = TelegramObfuscationResolver.resolveMarkMessageAsRead2Method(ReorderedMethodTargets::class.java)
        assertEquals("read", method.name)
        val args = buildArgsForMethod(method, listOf(11L, 45L), listOf(9, 7), listOf(true), listOf(null))
        disarmSelfDestructDeleteTask(args)
        assertEquals(listOf<Any?>(false, 11L, 45L, 9, 7, null), args.toList())
    }

    @Test
    fun invokeStaticBoolean_selectsCompatibleOverload() {
        assertTrue(
            invokeStaticBoolean(
                OverloadedBooleanMethods::class.java,
                "matches",
                arrayOf(TestUser()),
            ),
        )
        assertFalse(
            invokeStaticBoolean(
                OverloadedBooleanMethods::class.java,
                "matches",
                arrayOf(1L),
            ),
        )
    }

    @Test
    fun disarmSecretChatDeleteTask_updatesTtlInReorderedAndLegacyArgumentOrders() {
        val reordered = arrayOf<Any?>(123L, 60, 456L)
        disarmSecretChatDeleteTask(reordered)
        assertEquals(listOf<Any?>(123L, Int.MIN_VALUE, 456L), reordered.toList())

        val legacy = arrayOf<Any?>(123L, 456L, 60)
        disarmSecretChatDeleteTask(legacy)
        assertEquals(listOf<Any?>(123L, 456L, Int.MIN_VALUE), legacy.toList())

        val nonPositive = arrayOf<Any?>(123L, 0, 456L)
        disarmSecretChatDeleteTask(nonPositive)
        assertEquals(listOf<Any?>(123L, 0, 456L), nonPositive.toList())
        disarmSecretChatDeleteTask(null)
    }

    @Test
    fun disarmSelfDestructDeleteTask_findsBooleanFlagByType() {
        val args = arrayOf<Any?>(true, 7L, 29)
        disarmSelfDestructDeleteTask(args)
        assertEquals(listOf<Any?>(false, 7L, 29), args.toList())
        disarmSelfDestructDeleteTask(null)
    }

    @Test
    fun buildArgsForMethod_placesValuesByParameterType() {
        val secretRead =
            ReorderedMethodTargets::class.java.getDeclaredMethod(
                "secretRead",
                java.lang.Long.TYPE,
                java.lang.Integer.TYPE,
                java.lang.Long.TYPE,
            )
        assertEquals(
            listOf<Any?>(11L, 22, 33L),
            buildArgsForMethod(secretRead, longs = listOf(11L, 33L), ints = listOf(22)).toList(),
        )

        val mixed =
            ReorderedMethodTargets::class.java.getDeclaredMethod(
                "mixed",
                java.lang.Long.TYPE,
                java.lang.Integer.TYPE,
                Any::class.java,
                java.lang.Integer.TYPE,
                java.lang.Long.TYPE,
                java.lang.Boolean.TYPE,
            )
        assertEquals(
            listOf<Any?>(1L, 2, null, 4, 5L, true),
            buildArgsForMethod(
                mixed,
                longs = listOf(1L, 5L),
                ints = listOf(2, 4),
                booleans = listOf(true),
                objects = listOf(null),
            ).toList(),
        )
    }
}

private class TLRPC {
    class Chat
}

private class InputChannel(
    val channel_id: Long,
    val access_hash: Long,
)

@Suppress("UNUSED_PARAMETER")
private class ReorderedMethodTargets {
    fun linked(id: Long) = TLRPC.Chat()

    fun lookup(id: Long?) = TLRPC.Chat()

    fun unrelated(
        id: Long,
        mid: Int,
        taskId: Long,
    ) = Unit

    fun other(
        id: Long,
        mid: Int,
        taskId: Long,
    ) = Unit

    fun read(
        flag: Boolean,
        id: Long,
        task: Long,
        mid: Int,
        ttl: Int,
        channel: InputChannel?,
    ) = Unit

    fun delete(
        id: Long,
        mid: Int,
        callback: Any?,
        ttl: Int,
        task: Long,
        flag: Boolean,
    ) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun secretRead(
        dialogId: Long,
        ttl: Int,
        randomId: Long,
    ): String = "$dialogId:$ttl:$randomId"

    @Suppress("UNUSED_PARAMETER")
    fun mixed(
        chatId: Long,
        messageId: Int,
        payload: Any?,
        ttl: Int,
        taskId: Long,
        createDeleteTask: Boolean,
    ): String = "$chatId:$messageId:$ttl:$taskId:$createDeleteTask"
}

private class TestUser

private object OverloadedBooleanMethods {
    @JvmStatic
    fun matches(id: Long): Boolean = id != 1L

    @JvmStatic
    fun matches(user: TestUser): Boolean = user.javaClass == TestUser::class.java
}
