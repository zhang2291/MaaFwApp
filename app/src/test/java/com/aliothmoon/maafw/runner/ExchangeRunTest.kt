package com.aliothmoon.maafw.runner

import com.aliothmoon.maafw.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ExchangeRunTest {
    @Test fun startsOnlyExchangeAndDefaultsToPreview() {
        val id = RunConfigurationId("daily")
        val daily = RunConfiguration(id, "daily", listOf(ConfiguredTask("existing")))
        val base = UserConfiguration(configurations = listOf(daily), activeConfigurationId = id)
        val items = OptionValue.MultipleCases(listOf("test"))
        val draft = ExchangeRun.configuration(base, mapOf(ExchangeRun.ITEMS to items,
            ExchangeRun.MODE to OptionValue.SingleCase("bad"), "other" to items))
        val task = draft.configurations.single().tasks.single()
        assertEquals(ExchangeRun.TASK, task.taskName)
        assertEquals(items, task.optionValues[ExchangeRun.ITEMS])
        assertEquals(OptionValue.SingleCase(ExchangeRun.PREVIEW), task.optionValues[ExchangeRun.MODE])
        assertFalse(task.optionValues.containsKey("other"))
        assertEquals(daily, base.configuration(id))
    }

    @Test fun preservesExplicitPurchaseOnly() {
        val paid = OptionValue.SingleCase(ExchangeRun.PURCHASE)
        val draft = ExchangeRun.configuration(UserConfiguration(), mapOf(ExchangeRun.MODE to paid))
        assertEquals(paid, draft.configurations.single().tasks.single().optionValues[ExchangeRun.MODE])
    }
}
