package com.example.notes

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.DynamicIslandApp
import com.example.notifications.LocalTaskEntity
import com.example.notifications.TaskConstants
import com.example.ui.theme.IslandColors
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * F15 Local-Only Tasks Panel inside the Dynamic Island (strictly <= 4 rows visible).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TasksIslandCompactSection(
    app: DynamicIslandApp,
    accentColor: Color,
    useGlass: Boolean = true,
    onOpenFullTasks: (() -> Unit)? = null
) {
    val taskDao = remember(app) { app.database.taskDao() }
    val incompleteTasks by taskDao.observeIncomplete().collectAsState(initial = emptyList())
    val allTasks by taskDao.observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var quickDraft by remember { mutableStateOf("") }

    val visibleTasks = remember(incompleteTasks) {
        incompleteTasks.take(TaskConstants.MAX_VISIBLE_ISLAND_ROWS)
    }
    val overflowCount = (incompleteTasks.size - TaskConstants.MAX_VISIBLE_ISLAND_ROWS).coerceAtLeast(0)

    fun submitQuickTask() {
        val clean = quickDraft.trim().take(TaskConstants.MAX_TITLE_LENGTH)
        if (clean.isEmpty()) return
        if (allTasks.size >= TaskConstants.MAX_STORED_TASKS) {
            app.islandController.showTransientBanner("Task limit reached (${TaskConstants.MAX_STORED_TASKS} max)")
            return
        }
        app.soundManager.playTap()
        val nextOrder = (allTasks.maxOfOrNull { it.sortOrder } ?: 0) + 1
        scope.launch {
            taskDao.upsert(
                LocalTaskEntity(
                    id = UUID.randomUUID().toString(),
                    title = clean,
                    isDone = false,
                    createdAt = System.currentTimeMillis(),
                    sortOrder = nextOrder
                )
            )
            quickDraft = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("island_tasks_section"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(CircleShape)
                .background(if (!useGlass) Color(0xFF1F222A) else Color(0x1CFFFFFF))
                .border(0.75.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                .padding(horizontal = 10.dp)
        ) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.weight(1f)
            ) {
                if (quickDraft.isEmpty()) {
                    Text(
                        text = if (allTasks.size >= TaskConstants.MAX_STORED_TASKS) {
                            "Max 50 tasks reached"
                        } else {
                            "Add local task…"
                        },
                        color = IslandColors.TextTertiary,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
                BasicTextField(
                    value = quickDraft,
                    onValueChange = { quickDraft = it.take(TaskConstants.MAX_TITLE_LENGTH) },
                    singleLine = true,
                    textStyle = TextStyle(color = IslandColors.TextPrimary, fontSize = 11.5.sp),
                    cursorBrush = SolidColor(accentColor),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitQuickTask() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("island_task_quick_input")
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (quickDraft.isNotBlank()) 0.34f else 0.14f))
                    .clickable { submitQuickTask() }
                    .testTag("island_task_quick_add")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add task", tint = Color.White, modifier = Modifier.size(13.dp))
            }
        }

        if (allTasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No tasks yet — add above or in Notes → Tasks",
                    color = IslandColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            }
        } else if (visibleTasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(IslandColors.AccentGreen.copy(alpha = 0.14f))
                    .border(0.75.dp, IslandColors.AccentGreen.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "✓ All done (${allTasks.size} completed)",
                    color = IslandColors.AccentGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            visibleTasks.forEachIndexed { idx, task ->
                val shape = RoundedCornerShape(11.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(
                            if (!useGlass) Brush.verticalGradient(listOf(Color(0xFF1F222A), Color(0xFF161820)))
                            else Brush.linearGradient(listOf(Color(0x1EFFFFFF), accentColor.copy(alpha = 0.08f)))
                        )
                        .border(0.75.dp, Color.White.copy(alpha = 0.18f), shape)
                        .combinedClickable(
                            onClick = {
                                app.soundManager.playToggle(isOn = !task.isDone)
                                scope.launch { taskDao.setDone(task.id, !task.isDone) }
                            },
                            onLongClick = {
                                app.soundManager.playCollapse()
                                scope.launch { taskDao.deleteById(task.id) }
                            }
                        )
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("island_task_row_$idx")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .border(1.2.dp, accentColor.copy(alpha = 0.85f), CircleShape)
                    ) {
                        if (task.isDone) {
                            Icon(Icons.Filled.Check, contentDescription = "Done", tint = accentColor, modifier = Modifier.size(11.dp))
                        }
                    }
                    Text(
                        text = task.title,
                        color = IslandColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (overflowCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f))
                        .clickable { onOpenFullTasks?.invoke() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("island_tasks_more_footer"),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "+$overflowCount more — open app",
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Full Tasks CRUD Manager inside the app's Notes -> Tasks view (capped at 50 stored tasks).
 */
@Composable
fun TasksFullManagerCard(
    app: DynamicIslandApp,
    accentColor: Color
) {
    val taskDao = remember(app) { app.database.taskDao() }
    val allTasks by taskDao.observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var draft by remember { mutableStateOf("") }
    var lastDeletedTask by remember { mutableStateOf<LocalTaskEntity?>(null) }
    val atCap = allTasks.size >= TaskConstants.MAX_STORED_TASKS

    fun addTask() {
        val clean = draft.trim().take(TaskConstants.MAX_TITLE_LENGTH)
        if (clean.isEmpty() || atCap) return
        app.soundManager.playTap()
        val nextOrder = (allTasks.maxOfOrNull { it.sortOrder } ?: 0) + 1
        scope.launch {
            taskDao.upsert(
                LocalTaskEntity(
                    id = UUID.randomUUID().toString(),
                    title = clean,
                    isDone = false,
                    createdAt = System.currentTimeMillis(),
                    sortOrder = nextOrder
                )
            )
            draft = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_tasks_manager"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Local Tasks", color = IslandColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Local-only · up to 4 open tasks shown in Island",
                    color = IslandColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (atCap) IslandColors.AccentRed.copy(alpha = 0.22f)
                        else accentColor.copy(alpha = 0.18f)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${allTasks.size} / ${TaskConstants.MAX_STORED_TASKS}",
                    color = if (atCap) IslandColors.AccentRed else accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(TaskConstants.MAX_TITLE_LENGTH) },
                placeholder = {
                    Text(
                        if (atCap) "Task limit reached (50 max)" else "Add a local task (max 120 chars)...",
                        fontSize = 13.sp
                    )
                },
                singleLine = true,
                enabled = !atCap,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addTask() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                    focusedTextColor = IslandColors.TextPrimary,
                    unfocusedTextColor = IslandColors.TextPrimary
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("app_task_input")
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (!atCap && draft.isNotBlank()) accentColor else Color.White.copy(alpha = 0.12f))
                    .clickable(enabled = !atCap && draft.isNotBlank()) { addTask() }
                    .testTag("app_task_add_btn")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add task", tint = Color.White)
            }
        }

        val deleted = lastDeletedTask
        if (deleted != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(IslandColors.ObsidianCardElevated)
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Deleted \"${deleted.title.take(28)}\"",
                    color = IslandColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        scope.launch {
                            taskDao.upsert(deleted)
                            lastDeletedTask = null
                        }
                    }
                ) {
                    Text("Undo", color = accentColor, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (allTasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(IslandColors.ObsidianCardElevated)
                    .padding(vertical = 26.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No local tasks yet. Add one above!", color = IslandColors.TextSecondary, fontSize = 13.sp)
            }
        } else {
            allTasks.forEach { task ->
                val bgTint by animateColorAsState(
                    targetValue = if (task.isDone) Color(0x12FFFFFF) else IslandColors.ObsidianCardElevated,
                    animationSpec = tween(160),
                    label = "task_card_bg"
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(bgTint)
                        .border(0.85.dp, Color.White.copy(alpha = if (task.isDone) 0.08f else 0.16f), RoundedCornerShape(14.dp))
                        .clickable {
                            app.soundManager.playToggle(isOn = !task.isDone)
                            scope.launch { taskDao.setDone(task.id, !task.isDone) }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("app_task_item_${task.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (task.isDone) accentColor.copy(alpha = 0.28f) else Color.Transparent)
                            .border(1.4.dp, if (task.isDone) accentColor else IslandColors.TextSecondary, CircleShape)
                    ) {
                        if (task.isDone) {
                            Icon(Icons.Filled.Check, contentDescription = "Completed", tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = task.title,
                        color = if (task.isDone) IslandColors.TextTertiary else IslandColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = if (task.isDone) FontWeight.Normal else FontWeight.Medium,
                        textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            app.soundManager.playCollapse()
                            lastDeletedTask = task
                            scope.launch { taskDao.deleteById(task.id) }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete task",
                            tint = IslandColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
