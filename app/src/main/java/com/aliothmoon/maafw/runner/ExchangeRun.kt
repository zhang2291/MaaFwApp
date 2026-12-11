package com.aliothmoon.maafw.runner

import com.aliothmoon.maafw.domain.*

/** The exchange tab creates a one-task configuration in memory; daily settings stay untouched. */
object ExchangeRun {
    const val TASK = "秘盟兑换"
    const val MODE = "秘盟兑换运行方式"
    const val PREVIEW = "试走，不兑换"
    const val PURCHASE = "实际兑换"
    const val TIER = "兑换档位"
    const val ITEMS = "兑换物资"

    fun configuration(base: UserConfiguration, choice: Map<String, OptionValue>): UserConfiguration {
        val id = RunConfigurationId("mbcc-exchange-tool")
        val mode = choice[MODE].takeIf { it == OptionValue.SingleCase(PURCHASE) }
            ?: OptionValue.SingleCase(PREVIEW)
        val scoped = choice.filterKeys { it in setOf(TIER, ITEMS) } + (MODE to mode)
        return base.copy(
            activeConfigurationId = id,
            configurations = listOf(RunConfiguration(id, TASK, listOf(ConfiguredTask(
                taskName = TASK, optionValues = scoped, instanceId = id.value,
            )))),
        )
    }
}
