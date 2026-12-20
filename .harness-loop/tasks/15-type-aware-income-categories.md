---
status: todo
attempts: 0
title: "Make categories type-aware and add seeded income categories (Deposits, Salary, Savings)"
source: backlog.md
depends_on: nothing
---

## Task

# Goal
Make categories type-aware (EXPENSE vs INCOME) in the MonefyMe Android app and add three
seeded income categories: **Deposits**, **Salary**, **Savings**. The expense category
picker must show only expense categories; the income category picker must show only
income categories.

# Repo context (Kotlin, Android, Compose, Room; package `com.lorenzo.monefyme`)
- `app/src/main/java/com/lorenzo/monefyme/domain/TransactionType.kt` — existing
  `EXPENSE`/`INCOME` enum; `fromStorage` defaults unknown values to `EXPENSE`.
- `app/src/main/java/com/lorenzo/monefyme/data/local/entity/CategoryEntity.kt` — Room
  entity `categories` (id, normalizedName with a UNIQUE index, displayName, iconName?,
  colorArgb?). No type column yet.
- `app/src/main/java/com/lorenzo/monefyme/data/local/AppDatabase.kt` — DB `version = 2`,
  `exportSchema = true`, existing `MIGRATION_1_2` pattern, `SeedCallback` that inserts
  `(normalizedName, displayName)` pairs on `onCreate` only. Seed pairs are built in
  `app/src/main/java/com/lorenzo/monefyme/MonefyMeApp.kt` from `DefaultCategories.all`.
- `app/src/main/java/com/lorenzo/monefyme/ui/category/DefaultCategories.kt` — flat list of
  17 seeded expense `CategoryDef(displayName, ImageVector, Color)` plus fallback icon/color,
  aliases, and `findByName`. `CategoryDef.kt` currently has no type.
- `app/src/main/java/com/lorenzo/monefyme/ui/category/CategoryOrder.kt` — `seededFirst`
  picker ordering (seeded defaults first in definition order, then stored categories by id),
  deduplicating by normalized name.
- `app/src/main/java/com/lorenzo/monefyme/ui/category/CategoryAppearance.kt` and
  `CategoryIconRegistry.kt` — stored `iconName`/`colorArgb` win; otherwise UI resolves icon
  and color from `DefaultCategories.findByName(displayName)`; fallback otherwise.
- `app/src/main/java/com/lorenzo/monefyme/ui/viewmodel/MainViewModel.kt` —
  `pickerCategories` is currently `repository.observeCategories()` (unfiltered, one list for
  both transaction types), consumed by
  `app/src/main/java/com/lorenzo/monefyme/ui/screen/AddTransactionScreen.kt` (screen title
  already switches between "New expense" and "New income").
- `app/src/main/java/com/lorenzo/monefyme/data/repository/BudgetRepositoryImpl.kt` —
  `saveTransaction` validates amount > 0 and non-blank category, then `resolveCategoryId`
  looks up by normalized name or inserts a new category (icon/color null).
  `importCsv` derives the transaction type from the CSV amount sign (negative = EXPENSE,
  positive = INCOME) and resolves/creates categories without a type. `exportCsv` delegates
  to `app/src/main/java/com/lorenzo/monefyme/data/importer/MonefyCsvExporter.kt`
  (8-column Monefy layout; signed amount derived from the stored type; category name
  written as-is). Parser: `app/src/main/java/com/lorenzo/monefyme/data/importer/MonefyCsvParser.kt`.
- Tests: unit tests under `app/src/test/java/com/lorenzo/monefyme/...` (e.g.
  `DefaultCategoriesTest`, `CategoryOrderTest`, `CategoryAppearanceTest`,
  `MonefyCsvParserTest`, `MonefyCsvExporterTest`, `BudgetRepositoryImplTest`);
  instrumentation tests under `app/src/androidTest/...` (e.g.
  `BudgetRepositoryIntegrationTest`, `AddExpensePreselectedCategoryUiTest`).
- Per repo `AGENTS.md`: never commit automatically; any change under `app/src/main` must be
  accompanied by a change under `app/src/test` or `app/src/androidTest`.

# Requirements
1. **Schema + migration.** Add a `type` column to `categories` storing `TransactionType`
   names ("EXPENSE"/"INCOME", matching the `transactions.type` convention), NOT NULL with
   default 'EXPENSE' so all existing rows are backfilled as EXPENSE. Bump the Room database
   version to 3 and add `MIGRATION_2_3` following the existing `MIGRATION_1_2` style;
   register it in `getInstance`. Keep the Room exported schema JSON in sync
   (`exportSchema = true`).
2. **Uniqueness.** Change the categories uniqueness constraint to the composite
   `(normalizedName, type)` (drop the old unique index on `normalizedName` in the same
   migration), so the same display name may exist once per type. All category lookups
   (repository `resolveCategoryId`, DAO queries, `DefaultCategories.findByName` usage where
   type matters) become type-aware: look up/insert by (normalized name, type).
3. **Seeded income categories.** Add to `DefaultCategories` three income categories:
   - `Deposits` — green
   - `Salary` — dark green
   - `Savings` — pink
   Pick reasonable hex colors in the existing `0xFFRRGGBB` style and icons from the
   existing Material `Icons.Outlined` set already used in the project (the registry in
   `CategoryIconRegistry.kt` offers e.g. Savings/Work/LocalAtm-style options; choose
   whatever fits each category). Extend `CategoryDef` with a type (default `EXPENSE` for
   existing entries). Keep `all` coherent with the new type field (single list with a type
   per entry, or expense/income accessors — your choice, keep the public API tidy).
4. **Seeding.** Fresh installs must seed the three income categories with the correct type:
   update `SeedCallback`/`MonefyMeApp.kt` seeding so the `type` column is included.
5. **Migration for existing installs.** `MIGRATION_2_3` must also:
   a. insert the three income seed categories (INSERT OR IGNORE, type 'INCOME',
      iconName/colorArgb null so the UI resolves them from `DefaultCategories` like other
      seeded categories);
   b. defensively remap any INCOME transactions whose categoryId points at an EXPENSE-typed
      category to the `Deposits` income category. On well-formed data this is a no-op — it
      exists only so the income picker never shows an expense category.
6. **Type-filtered pickers.** The category picker on the "New expense" screen must list only
   EXPENSE-typed categories; on "New income" only INCOME-typed ones. Keep the seeded-first
   ordering within each type (`CategoryOrder` becomes type-aware; its name-based
   deduplication must respect type). Wire the filtering where the picker list is produced
   (e.g. `MainViewModel.pickerCategories` / repository query / screen), whichever is cleanest
   given the existing structure. The pie-chart-driven preselection flow
   (`MainViewModel.requestAddExpense`) is expense-only and must keep working.
7. **Repository behavior.** `saveTransaction` resolves the category with the transaction's
   type (an income transaction saves/links an INCOME-typed category, an expense an
   EXPENSE-typed one), keeping the existing validation rules.
8. **CSV import/export.** Import (`importCsv`) must resolve/create categories with the type
   derived from the amount sign (positive → INCOME, negative → EXPENSE); a positive row whose
   category name only exists as EXPENSE must resolve to (or create) an INCOME category of
   that name, not reuse the expense one. Export format stays byte-compatible with the current
   8-column Monefy layout; verify income rows and the new categories round-trip
   (export → import preserves type and category).
9. **Out of scope.** The pie chart and `ExpenseSlice`/expense aggregation stay expenses-only;
   do not add income visualizations. Do not change the CSV column layout or date format.

# Code quality
- Follow existing patterns and naming; keep changes modular (schema/migration, defaults +
  ordering, viewmodel/repository, importer/exporter).
- Docstrings/KDoc where the existing files have them (e.g. `CategoryOrder`, exporter).
- No new third-party dependencies. Idiomatic Kotlin; keep `TransactionType` as the single
  source of truth for the two types.

# Tests (required by repo policy)
- Update/extend unit tests to cover: the three new income defaults (names, types, colors);
  type-filtered `CategoryOrder` ordering; type-aware `resolveCategoryId`/import (positive
  amount → INCOME category creation/reuse, negative → EXPENSE); exporter unchanged behavior
  with typed categories. Adjust existing tests that assume a flat untyped category list
  (`DefaultCategoriesTest`, `CategoryOrderTest`, etc.).
- Add a Room migration test for v2→v3 if the existing test setup supports it (see
  `app/src/androidTest/.../BudgetRepositoryIntegrationTest.kt`); otherwise cover the
  migration logic via unit tests with fakes and note the limitation.
- Instrumentation/UI tests may be updated for compilation but do not need to be run;
  `connectedDebugAndroidTest` is intentionally excluded from verification.

# Verification (acceptance criteria)
- Run `.\set-env-variables.ps1` first (per AGENTS.md), then `.\gradlew.bat testDebugUnitTest`
  — it must pass. The app must compile (`.\gradlew.bat assembleDebug`).
- Behavior checks: adding an expense shows only expense categories; adding an income shows
  only Deposits/Salary/Savings plus any stored income categories; saving an income
  transaction links an INCOME-typed category; importing the tracked sample
  `Monefy.Data.29-10-2026.csv` produces the same inserted/duplicate/invalid counts as before,
  with positive-amount rows linked to INCOME-typed categories.
- Do not commit anything to git.

## Definition of done

- [ ] `categories` has a NOT NULL `type` column ("EXPENSE"/"INCOME"); Room version bumped to
      3 with a registered `MIGRATION_2_3`; existing rows backfilled as EXPENSE; exported
      schema JSON in sync
- [ ] Uniqueness is the composite `(normalizedName, type)`; all category lookups/inserts
      (repository, DAO, defaults resolution where type matters) are type-aware
- [ ] `Deposits` (green), `Salary` (dark green), `Savings` (pink) exist as seeded INCOME
      categories on fresh installs (SeedCallback) and for existing installs (MIGRATION_2_3)
- [ ] MIGRATION_2_3 defensively remaps INCOME transactions pointing at EXPENSE-typed
      categories to `Deposits` (no-op on well-formed data)
- [ ] "New expense" picker lists only EXPENSE categories; "New income" picker only INCOME
      categories; seeded-first ordering preserved within each type; pie-chart expense
      preselection flow unaffected
- [ ] `saveTransaction` resolves/links the category matching the transaction type
- [ ] CSV import resolves/creates categories by amount sign (positive → INCOME, never
      reusing an EXPENSE-typed name); export layout unchanged; income rows round-trip
- [ ] Pie chart and expense aggregation remain expenses-only; no CSV format changes
- [ ] Unit tests updated/added (defaults, type-filtered ordering, type-aware resolution and
      import, exporter); `./gradlew testDebugUnitTest` is green
- [ ] App compiles: `./gradlew assembleDebug`