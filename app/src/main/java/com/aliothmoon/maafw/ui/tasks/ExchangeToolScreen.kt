package com.aliothmoon.maafw.ui.tasks

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aliothmoon.maafw.config.ConfigurationResolver
import com.aliothmoon.maafw.domain.OptionValue
import com.aliothmoon.maafw.domain.UserConfiguration
import com.aliothmoon.maafw.project.ProjectState
import com.aliothmoon.maafw.runner.ExchangeRun
import com.aliothmoon.maafw.runner.isBusy
import com.aliothmoon.maafw.session.SessionIntent
import com.aliothmoon.maafw.session.SessionUiState

@Composable
internal fun ExchangeToolScreen(state: SessionUiState, onIntent: (SessionIntent) -> Unit, modifier: Modifier) {
    val definition = (state.projectState as? ProjectState.Ready)?.definition
    val environment = state.environment
    var options by remember(definition, environment) { mutableStateOf<Map<String, OptionValue>>(emptyMap()) }
    var confirm by remember(definition, environment) { mutableStateOf<Map<String, OptionValue>?>(null) }
    val task = remember(definition, environment, options) {
        if (definition?.task(ExchangeRun.TASK) == null) null else
            ConfigurationResolver.resolve(definition, ExchangeRun.configuration(
                UserConfiguration(activeResourceName = environment?.resource?.name,
                    activeControllerName = environment?.controller?.name), options,
            )).activeConfiguration?.tasks?.singleOrNull()
    }
    val busy = state.runner.phase.isBusy || state.gachaCollecting || state.inventoryCollecting
    val ready = task?.applicable == true && !state.configurationLocked && !busy &&
        (options[ExchangeRun.ITEMS] as? OptionValue.MultipleCases)?.cases?.isNotEmpty() == true &&
        (options[ExchangeRun.TIER] as? OptionValue.MultipleCases)?.cases?.isEmpty() != true
    val purchase = options[ExchangeRun.MODE] == OptionValue.SingleCase(ExchangeRun.PURCHASE)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (task == null) {
            Text("当前资源不包含秘盟兑换。更新任务资源后可用。")
        } else {
            Text("只运行秘盟兑换，不改动日常任务。请选档位和物资。")
            TaskOptionContent(task, state.configurationLocked || busy, { name, value ->
                options = options + (name to value)
            }, Modifier.weight(1f))
            if (!task.applicable) Text("当前资源或控制器不支持这个任务。")
            Button(
                onClick = {
                    if (purchase) confirm = options
                    else onIntent(SessionIntent.Start(exchange = options))
                },
                enabled = ready,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (purchase) "确认实际兑换…" else "试走，不兑换") }
        }
        if (busy) OutlinedButton(onClick = { onIntent(SessionIntent.Stop) }) { Text("停止当前运行") }
    }
    confirm?.let { selected ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("确认实际兑换？") },
            text = { Text("会花费功绩点，对所选物资按当月限购数量兑换。试走不会兑换。") },
            confirmButton = {
                TextButton(enabled = ready, onClick = {
                    confirm = null
                    options = options - ExchangeRun.MODE
                    onIntent(SessionIntent.Start(exchange = selected))
                }) { Text("确认兑换") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
        )
    }
}
