package dev.xyenon.mxgram

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** Stable key for a message; survives new [MessageObject] instances for the same server message. */
internal fun messageIdentity(messageObject: Any): String? =
    try {
        val dialogId = TelegramObfuscationResolver.getMessageDialogId(messageObject)
        val id = TelegramObfuscationResolver.getMessageId(messageObject)
        "$dialogId:$id"
    } catch (_: Throwable) {
        null
    }

/**
 * Mirrors [ChatActivity.isPeerNoForwards] / [MessagesController.isChatNoForwards] using raw
 * [TLRPC.Chat] / [TLRPC.UserFull] fields. Does not call hooked [MessagesController] helpers.
 * Verified against Telegram Android 12.9.2 (6991).
 */
internal fun isPeerNoForwardsFromRawPeerState(chatActivity: Any): Boolean =
    try {
        val chatActivityClass = chatActivity.javaClass
        val currentChat =
            TelegramObfuscationResolver.findChatCurrentChatFieldOrNull(chatActivityClass)?.get(chatActivity)
                ?: findMethodOrNull(chatActivityClass, "getCurrentChat")?.invoke(chatActivity)
        if (currentChat != null) {
            isChatNoForwardsFromRawChat(chatActivity, currentChat)
        } else {
            val userInfo =
                TelegramObfuscationResolver.findChatUserInfoFieldOrNull(chatActivityClass)?.get(chatActivity)
            isUserNoForwardsFromRawUserFull(userInfo)
        }
    } catch (_: Throwable) {
        false
    }

private fun isChatNoForwardsFromRawChat(
    chatActivity: Any,
    chat: Any,
): Boolean {
    val migratedToRef =
        try {
            findField(chat.javaClass, "migrated_to").get(chat)
        } catch (_: NoSuchFieldException) {
            null
        }
    if (migratedToRef != null) {
        val channelId =
            try {
                findField(migratedToRef.javaClass, "channel_id").getLong(migratedToRef)
            } catch (_: NoSuchFieldException) {
                0L
            }
        if (channelId != 0L) {
            val messagesController =
                chatActivity.javaClass.getMethod("getMessagesController").invoke(chatActivity) ?: return false
            val getChatMethod =
                TelegramObfuscationResolver.resolveMessagesControllerGetChatMethod(messagesController.javaClass)
            val migratedChat =
                when {
                    getChatMethod == null -> {
                        null
                    }

                    getChatMethod.parameterTypes[0] == java.lang.Long.TYPE -> {
                        getChatMethod.invoke(messagesController, channelId)
                    }

                    else -> {
                        getChatMethod.invoke(messagesController, java.lang.Long.valueOf(channelId))
                    }
                }
            if (migratedChat != null) {
                return readBooleanField(migratedChat, "noforwards")
            }
        }
    }
    return readBooleanField(chat, "noforwards")
}

private fun isUserNoForwardsFromRawUserFull(userFull: Any?): Boolean {
    if (userFull == null) {
        return false
    }
    val peerEnabled = readBooleanField(userFull, "noforwards_peer_enabled")
    val myEnabled = readBooleanField(userFull, "noforwards_my_enabled")
    return peerEnabled || myEnabled
}

private fun readBooleanField(
    instance: Any,
    name: String,
): Boolean =
    try {
        findField(instance.javaClass, name).getBoolean(instance)
    } catch (_: Throwable) {
        false
    }

/** Matches fillMessageMenu: peer restriction or per-message [TLRPC.Message.noforwards]. */
internal fun shouldRepeatPlusOneWithoutForwardHeader(
    chatActivity: Any,
    messageObject: Any,
): Boolean = isPeerNoForwardsFromRawPeerState(chatActivity) || isMessageNoForwardsForPlusOne(messageObject)

internal fun isMessageNoForwardsForPlusOne(messageObject: Any): Boolean {
    if (PlusOneNoForwardsTracker.contains(messageObject)) {
        return true
    }
    return try {
        val messageOwner = TelegramObfuscationResolver.getMessageOwner(messageObject) ?: return false
        readBooleanField(messageOwner, "noforwards")
    } catch (_: Throwable) {
        false
    }
}

internal object PlusOneNoForwardsTracker {
    private const val MAX_KEYS = 2048
    private val keys = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun mark(messageObject: Any) {
        val key = messageIdentity(messageObject) ?: return
        synchronized(keys) {
            if (keys.size >= MAX_KEYS) {
                keys.clear()
            }
            keys.add(key)
        }
    }

    fun contains(messageObject: Any): Boolean {
        val key = messageIdentity(messageObject) ?: return false
        return keys.contains(key)
    }
}

/**
 * Re-sends message content without a forward header via Telegram
 * [SendMessagesHelper.processForwardFromMyName] (12.9.2 / 6991): text entities, web previews,
 * photos, documents, stickers, geo, contacts, etc.
 */
internal fun invokeProcessForwardFromMyName(
    chatActivity: Any,
    messageObject: Any,
    replyToMsgOverride: Any? = null,
    logError: (String, Throwable) -> Unit,
): Boolean {
    return try {
        val dialogId = TelegramObfuscationResolver.getChatDialogId(chatActivity)
        val sendMessagesHelper =
            findMethodOrNull(chatActivity.javaClass, "getSendMessagesHelper")?.invoke(chatActivity)
                ?: chatActivity.javaClass.getMethod("getSendMessagesHelper").invoke(chatActivity)
                ?: return false
        val processForwardFromMyName =
            findDeclaredMethodByNameAndArity(
                sendMessagesHelper.javaClass,
                "processForwardFromMyName",
                5,
            ) ?: sendMessagesHelper.javaClass.declaredMethods.firstOrNull { m ->
                m.parameterCount == 5 &&
                    m.parameterTypes[0].isAssignableFrom(messageObject.javaClass) &&
                    m.parameterTypes[1] == java.lang.Long.TYPE &&
                    m.parameterTypes[2] == java.lang.Long.TYPE &&
                    m.parameterTypes[3] == java.lang.Long.TYPE
            } ?: return false
        val monoForumPeer =
            TelegramObfuscationResolver
                .resolveChatSendMonoForumPeerIdMethodOrNull(chatActivity.javaClass)
                ?.invoke(chatActivity) as? Long ?: return false
        val suggestionMethod =
            TelegramObfuscationResolver.resolveChatSendMessageSuggestionParamsMethodOrNull(
                chatActivity.javaClass,
                processForwardFromMyName.parameterTypes[4],
            )
        val suggestionParams =
            if (suggestionMethod != null) {
                suggestionMethod.invoke(chatActivity)
            } else {
                val suggestionField =
                    TelegramObfuscationResolver.findChatMessageSuggestionParamsFieldOrNull(
                        chatActivity.javaClass,
                        processForwardFromMyName.parameterTypes[4],
                    ) ?: return false
                suggestionField.get(chatActivity)
            }

        val replyField = TelegramObfuscationResolver.findReplyMessageObjectField(messageObject.javaClass)
        val previousReply = replyField.get(messageObject)
        try {
            // processForwardFromMyName copies this field into the outgoing message. A regular tap
            // must clear it; only a long press supplies a non-null override.
            replyField.set(messageObject, replyToMsgOverride)
            processForwardFromMyName.isAccessible = true
            processForwardFromMyName.invoke(
                sendMessagesHelper,
                messageObject,
                dialogId,
                0L,
                monoForumPeer,
                suggestionParams,
            )
        } finally {
            replyField.set(messageObject, previousReply)
        }
        true
    } catch (t: Throwable) {
        logError("Failed to +1 repeat message via processForwardFromMyName", t)
        false
    }
}

internal fun invokeProcessForwardFromMyNameBatch(
    chatActivity: Any,
    messages: List<Any>,
    logError: (String, Throwable) -> Unit,
) {
    for (message in messages) {
        invokeProcessForwardFromMyName(chatActivity, message, replyToMsgOverride = null, logError)
    }
}
