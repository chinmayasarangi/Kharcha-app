package com.kharcha.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import com.kharcha.app.ui.ios.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.kharcha.app.data.Category
import com.kharcha.app.data.CategoryGroup
import com.kharcha.app.data.TxnType
import com.kharcha.app.ui.MainViewModel
import com.kharcha.app.ui.components.AppIcons
import com.kharcha.app.ui.components.CategoryEditDialog
import com.kharcha.app.ui.components.IconBadge
import com.kharcha.app.ui.components.ScreenScaffold
import com.kharcha.app.ui.components.SectionCard
import com.kharcha.app.ui.components.SectionTitle
import com.kharcha.app.util.Fmt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoriesScreen(vm: MainViewModel, nav: NavHostController) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    var editing by remember { mutableStateOf<Category?>(null) }
    val type = if (tab == 0) TxnType.EXPENSE else TxnType.INCOME
    val tops = categories.filter { it.parentId == null && it.type == type }

    ScreenScaffold(
        title = "Categories",
        onBack = { nav.popBackStack() },
        fab = {
            FloatingActionButton(onClick = {
                editing = Category(
                    name = "", type = type, group = if (type == TxnType.INCOME) CategoryGroup.INCOME else CategoryGroup.NEEDS,
                    sortOrder = (tops.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                )
            }) { Icon(Icons.Filled.Add, "Add category") }
        },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            com.kharcha.app.ui.ios.SegmentedControl(listOf("Expense", "Income"), tab, { tab = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val groups = if (type == TxnType.EXPENSE) listOf(CategoryGroup.NEEDS, CategoryGroup.WANTS, CategoryGroup.SAVINGS)
                else listOf(CategoryGroup.INCOME)
                groups.forEach { g ->
                    val inGroup = tops.filter { it.group == g || (type == TxnType.INCOME) }
                    if (inGroup.isNotEmpty()) {
                        if (type == TxnType.EXPENSE) item(key = "g$g") { SectionTitle(g.label) }
                        items(inGroup, key = { it.id }) { c ->
                            val subs = categories.filter { it.parentId == c.id }
                            SectionCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconBadge(AppIcons.of(c.icon), Color(c.color), 40.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name, fontWeight = FontWeight.Medium)
                                        if (c.budget > 0) Text("Budget ${Fmt.money(c.budget)}/month",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { editing = c }) { Icon(Icons.Filled.Edit, "Edit ${c.name}") }
                                }
                                Spacer(Modifier.height(6.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    // iOS-style capsules: grey for each sub-category, blue tint for "add".
                                    subs.forEach { s -> com.kharcha.app.ui.ios.FilterChip(false, { editing = s }, { Text(s.name) }, Modifier.padding(vertical = 3.dp)) }
                                    com.kharcha.app.ui.ios.FilterChip(
                                        selected = false,
                                        onClick = {
                                            editing = Category(name = "", type = c.type, group = c.group, parentId = c.id,
                                                icon = c.icon, color = c.color, sortOrder = subs.size)
                                        },
                                        label = { Text("Add", color = MaterialTheme.colorScheme.primary) },
                                        modifier = Modifier.padding(vertical = 3.dp),
                                        leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { c ->
        CategoryEditDialog(
            c,
            onDismiss = { editing = null },
            onSave = { updated ->
                vm.io { vm.repo.saveCategoryWithSubs(updated) }
                editing = null
            },
            onDelete = if (c.id != 0L) ({ vm.io { vm.repo.deleteCategory(c) }; editing = null }) else null,
        )
    }
}
