package com.genesis.app.ai

import com.genesis.automation.ui.AgentCommand
import com.genesis.automation.ui.ChatMessage
import com.genesis.extensions.FailoverChat

/**
 * The person's main AI first, then every other saved key: when one is over its free limit, down,
 * or refuses its key, the next answers the same request (see [FailoverChat] for the agent loop).
 */
class FailoverModel(
    private val chain: List<AiModel>,
    private val labels: List<String>,
    private val onSwitch: (String, String) -> Unit = { _, _ -> },
) : AiModel {
    init { require(chain.isNotEmpty() && chain.size == labels.size) }

    private suspend fun <T> first(block: suspend (AiModel) -> T): T {
        var error: AiException? = null
        for ((i, m) in chain.withIndex()) {
            try {
                val r = block(m)
                if (i > 0) onSwitch(labels[0], labels[i])
                return r
            } catch (e: AiException) {
                if (!FailoverChat.switchable(e.httpCode?.toString())) throw e
                error = error ?: e
            }
        }
        throw error!!
    }

    override suspend fun understand(command: String): AgentCommand = first { it.understand(command) }
    override suspend fun summarize(contact: String, messages: List<ChatMessage>): String = first { it.summarize(contact, messages) }
    override suspend fun autoReply(owner: String, contact: String, history: List<Pair<Boolean, String>>, style: String?, dialect: String): String =
        first { it.autoReply(owner, contact, history, style, dialect) }
    override suspend fun suggestReplies(contact: String, history: List<Pair<Boolean, String>>): List<String> = first { it.suggestReplies(contact, history) }
    override suspend fun digest(chats: List<Pair<String, List<String>>>): String = first { it.digest(chats) }
}
