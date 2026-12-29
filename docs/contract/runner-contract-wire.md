# SANTA Runner Contract — Wire tier (`santa-wire/v1`, byte round-trip)

> **Status: the committed result-shape contract for the wire tier (`santa-wire/v1`).** A
> lean companion to the frozen eval contract — it specifies *only* what is wire-specific and
> inherits the rest (totality, never-panic, faithful outcomes, comparator topology) from
> [`runner-contract.md`](./runner-contract.md). The wire tier is a *parallel track*, not a
> successor; the eval contract is untouched and its §7 reserves exactly this companion.
>
> Machine-checkable schemas:
> [`schema/santa-wire.vector.schema.json`](../../schema/santa-wire.vector.schema.json),
> [`schema/santa-wire.actuals.schema.json`](../../schema/santa-wire.actuals.schema.json).
> Grading rules: the type `wire` in [`vectors/grading.json`](../../vectors/grading.json) ([`grading.md`](grading.md));
> executable oracle: its cases in [`oracle/verdicts-grading.json`](../../oracle/verdicts-grading.json).

## 1. What a wire runner is

Same `run(vector) → actuals` shape as eval (`runner-contract.md` §1), with the result a
**serialization round-trip** instead of value+cost.

- A **wire vector** is a committed JSON file under [`/vectors/wire`](../../vectors/wire/):
  an envelope (`schema: "santa-wire/v1"`, `op`, `blessed_by`, `entries`) carrying a list of
  `entries`. Each entry is `{ name, kind, source, bytes_hex, version }` with an **optional
  `expected_bytes_hex`**. When absent, the blessed expected *is the entry's own `bytes_hex`*
  (round-trip to self): the JVM-canonical bytes for that object. When present (a **non-identity
  round-trip**), the runner is still fed `bytes_hex` as input, but the grade compares its output
  against `expected_bytes_hex` — the JVM-canonical bytes, which differ from the (non-canonical) input. `source` is **per entry** (not the
  envelope), so one slice — e.g. `Box` — can hold vectors vendored from several frameworks
  (ergots + Fleet), each tagged with its origin; the provenance dir follows (framework source
  ⇒ `vendored`, `testnet:`/`santa:` ⇒ `authored`).
- **A wire file holds one kind**: every entry's `kind` is the same (`./validate` enforces it). The
  file is the unit `conform` selects by a runner's declared `kinds` (runner-integration.md §2).
- **`activation_rule: true`** (optional envelope field, after `blessed_by`; absent = false) marks a
  file built to grade a consensus rule tied to the activated script version: the
  `{Box,Transaction,BlockTransactions}.tree_version_above_activated` files, where a tree above it
  is refused, with that rule's controls. A runner that declares `activation: false` is not graded on
  such a file. The marker is per file: three of their rows (v6 `Box` / `Transaction` #7 and #11, v5
  `BlockTransactions` #4) are decided by the size-bit rule 1012 alone, which `tree_nested_degrade`
  also grades, without this marker. A rule tied only to the TREE's version (e.g.
  `ErgoTree.numeric_methodcall_version_gate`) is not marked.
- **`script_rule: true`** (optional envelope field, right after `activation_rule`; absent = false) marks a
  file whose every entry the reference refuses because of a script inside the object: it threw while
  `ErgoTreeSerializer` was reading that script or writing it back. A runner that declares `scripts: false`
  copies scripts as bytes, so it cannot refuse such an object for its script, and is not graded on such a file.
  - The blessers' writer sorts the refusals by the reference's own stack trace (`ScriptRule` in
    `jvm-blesser/`). Beside other entries, they get a file of their own, `<op>_script_refusals`. An entry
    keeps its name there, so a `#n` in a description may stand in either file.
  - Unmarked, so `scripts` never takes them out of scope: a refusal decided outside the scripts (a creation
    height, a register, an extension id), and every accept, the ones whose script the reference writes back
    as other bytes included, since a transaction's id is the hash of the bytes it writes.
  - An `ErgoTree` file is never marked. There the script is the object itself, and a runner that parses
    none leaves the kind out of its `kinds`.
- **Actuals** is the runner's output: a JSON object mapping each entry's `name` to the
  runner's **`{ bytes_hex, error }`** — its reserialization of the input bytes.

**Round-trip to self.** The runner parses `bytes_hex` with the serializer for `kind`,
reserializes, and emits the result. It is **nice** iff `actuals[name].bytes_hex` equals the
entry's `bytes_hex` (lower-case exact) and `error` is null. This intentionally collapses the
eval contract's "runner never reads `expected`" rule — round-trip's answer *is* its input
(see §5). **Version is an input** as in eval: the runner reserializes under the entry's
declared `(activated, ergoTree)`.

## 2. Result shape (actuals)

Mirrors the eval totality model (`runner-contract.md` §3) with `value`+`cost` replaced by a
single `bytes_hex` — **the wire tier has no cost dimension.**

- **Success:** `{ "bytes_hex": "<reserialization>", "error": null }`.
- **Failure (recognized):** `{ "bytes_hex": null, "error": "errored", "reason": "<message>" }` —
  the serializer's parse/reserialize threw (it rejected bytes the JVM blessed — a real
  divergence). `reason` carries the codec's own message (diagnostic, never graded; optional).
- **Not-implemented:** `{ "bytes_hex": null, "error": "not-implemented" }` — the runner has
  no serializer reachable for this `kind`.
- **Panicked:** `{ "bytes_hex": null, "error": "panicked", "note": "<message>" }` — any
  other uncaught throw, caught so the run continues; also the landing for the
  implementation's **own** failure to hold/represent a value. Graded coal **unconditionally**.

`error` null ⇔ `bytes_hex` present (the asymmetry the actuals schema pins); `note` present
iff `error == "panicked"`; `reason` is an optional diagnostic on any non-success outcome
(typically `errored`), never graded. A wire conformer is inherently **cost-less** — it declares
`tiers: ["wire"]` and `cost` is not a wire concept.

## 3. Grading — the single `roundtrip` verdict

Per entry the comparator emits **one** verdict (no value/cost split, no amber):

- **`roundtrip` nice** iff `bytes_hex` lower-case exact-equality **and** `error` null.
- **`roundtrip` differ** otherwise — the runner produced bytes, they just aren't canonical
  (the analog of an eval value-mismatch) → **coal, the deliverable.** A recognized
  `errored` and a byte mismatch both land here.
- **`not-implemented` → coverage**, coal — always a real coverage finding (exactly as eval
  §5: it never matches, so it is surfaced, not hidden).
- **`panicked` → coal unconditionally** — a crash is not a clean rejection.
- **Reject entries** (the vector entry carries `"error": "errored"`: the JVM rejects `bytes_hex` at
  parse, or parses it and refuses to write it back, so there is no canonical output): **`reject` nice**
  iff the actual is `errored`. Producing bytes is the **over-accept** — coal, whatever the bytes.

Precedence is every tier's ([`grading.md`](grading.md) §2): **exceeded → panicked → not-implemented →
roundtrip / reject**. These rules are the grading type `wire` in `vectors/grading.json`; its cases in
`oracle/verdicts-grading.json` are the executable form of this section (reproduced by every interpreter, SANTA's
in `santa-check`'s `tests/oracle.rs`).

## 4. Totality, never-panic, faithful outcomes (inherited)

Unchanged from `runner-contract.md` §3:

- **Totality & never-panic.** Every entry yields exactly one outcome; no entry is dropped,
  and no single entry aborts the file. A would-be crash is caught and surfaced as
  `panicked` (coal, message in `note`), never propagated.
- **Faithful outcomes — the runner never excuses the implementation.** A serializer's own
  failure on bytes it cannot hold is `errored`/`panicked`, recorded as it happened, never
  softened into an "excuse" tag. A gap in the **SANTA harness** (a serializer the conformer
  cannot reach through its public API) is the runner's `not-implemented` at that surface,
  with the cause routed/documented — a defect to close, not a standing outcome. (This is
  why, as in eval, there is no `unrepresentable` tag.)
- **No oracle dependency.** Producing actuals needs only the vector bytes plus the runner's
  own serializer — no JVM, no network.

## 5. Kind dispatch & the honest limitation

- **`kind`** selects the serializer the runner dispatches on — the initial set is
  `{ Constant, Box, Transaction, Header, SigmaBoolean, ErgoTree }`, extensible; `BlockTransactions` is
  added. A `kind` the runner neither serializes nor has declared out of its scope (`kinds`,
  runner-integration §2) is `not-implemented` (§2), never a silent skip.
- **`BlockTransactions`** is a block's transactions section as the JVM frames it: the 32-byte header
  id, `VLQ(10,000,000 + blockVersion)` (block version > 1), the VLQ tx count, then the transactions.
  The runner parses the transactions one after another from the section's bytes, as a node parses a
  block, and re-serializes the section. The JVM gives each transaction a fresh reader (ergo v6.0.7
  `ErgoTransactionSerializer.parse`): no nesting level, constant or ValDef state carries from one
  transaction to the next. rudolph grades it through ergo-core's `BlockTransactionsSerializer`, which
  needs the `SANTA_TX_BLESSER` build.
  - **A section takes its version context from its own block version, not from the entry's `version`.**
    From block version 4 the JVM parses each transaction under (blockVersion − 1, blockVersion − 1); below
    that it parses them outside any version context (ergo v6.0.7 `BlockTransactions.scala:184-202`), on a
    thread at the default (1, 1) (sigma-state `VersionContext.scala:58-61`). There a tree's version is not
    compared with the activated one (`:20`), so a block of version 3 takes an output whose tree is v4, and a
    block of version 4 does not. The entry's `version` is nominal for this kind: a runner must not apply it
    to the section, and rudolph parses a section outside the entry's pair.
- An **`ErgoTree`-kind round-trip
  MUST re-serialize the parsed tree from structure**, not emit a cached/preserved copy of the input
  bytes (the JVM's `ErgoTree.bytes` echo, sigma-rust's template-bytes cache) — else it does not
  exercise the type/name re-encode the kind exists to test (e.g. the STypeVar UTF-8 surrogate fork).
- **Echo-cheat blind spot (named, not hidden).** Round-trip-to-self cannot observe the
  intermediate structure, so a runner that returns its input unparsed passes every vector.
  This is accepted: a conformer's author *wants* to surface their own serializer's bugs, and
  the canonicalize-bless already catches serialize-side divergences (JVM-vs-sigma-rust)
  before any runner runs. The blind spot is closed by the **deferred** arms below.

## 6. Relationship & further arms

The eval contract is frozen and untouched; this companion adds the wire result shape beside
it (the `schema` discriminator routes between them). The reject arm below is live; the other
arms are named non-goals, to be specified when built (do not implement against them):

- **Wire reject/mutation arm — LIVE** (§3; `error` in `schema/santa-wire.vector.schema.json`):
  bytes the JVM rejects at parse, each built so a lenient parser round-trips them cleanly and the
  over-accept surfaces as bytes rather than an incidental EOF. Families in `wire/v6/authored/` (a family
  with other rows has its script refusals in `<op>_script_refusals`, §1): the
  soft-fork SHeader-constant rejects and v1 SHeader `powDistance` bounds / zero canonicalization
  (`{Constant,ErgoTree}.sheader_v1_pow_distance`); a group element whose 33 bytes start with 0x05 over a valid x (only 0x00, 0x02
  and 0x03 parse; in a GroupElement, ProveDlog or ProveDHTuple constant, a ProveDlog SigmaBoolean, and a P2PK tree
  unsized or size-flagged, the size bit not degrading it —
  `{Constant,SigmaBoolean,ErgoTree}.group_element_compressed_prefix`); the ContextExtension bounds (count ≥ 128, id ≥ 0x80 —
  `Transaction.context_extension_{count,id}_bound`); the ContextExtension value rules (a v6-only
  type — Option, Header or UnsignedBigInt, also inside a collection or tuple — rejected by
  `CheckV6Type`, rule 1019; a value nested past the reader's 110-level cap —
  `Transaction.context_extension_{v6_type,depth_bound}`); the same 110-level cap on every other
  path the JVM's per-transaction level counter runs through (a register value, a tree body, a
  segregated tree constant, a SigmaBoolean, a Box nested in an extension, and the levels a
  soft-fork-degraded tree leaves on the reader — `Transaction.{register,tree_body,
  segregated_constant,sigma_boolean,nested_box}_depth_bound`,
  `Transaction.{degraded_tree,nested_degrade}_depth_leak`); a box's tree read window (4096 bytes
  from the tree's start, replacing the box window; checked before each read but not before a peek —
  `{Box,Transaction}.tree_read_window`); the root-type check on unsized trees
  (`{Box,Transaction}.tree_root_type_check`); the function type code 0x70 in a value (a sized tree's 0x70
  constant degrades instead — `{Box,Transaction}.func_type_code`); a `ValUse` with no `ValDef`, which
  rejects even in a size-flagged tree (`{Box,Transaction}.tree_valuse_unbound`); the degrade gate that
  rule belongs to (a size-flagged tree degrades only on a `ValidationException`, so any other parse
  failure inside it rejects — an out-of-store placeholder, type code 0, an unknown SigmaBoolean opcode,
  a BigInt over 32 bytes, a `ValDef` id past `Int.MaxValue`, a malformed `FunDef` or function type
  parameter, a Box constant with a bad height or registers — `{Box,Transaction}.tree_degrade_gate`);
  which node constructors check their operands at parse (most check nothing, so a node on an operand
  of the wrong type parses; `Append`/`Slice` on a non-collection, `EQ(Int, Long)` from tree v3, `GT` on
  Booleans, `BitOr` on Booleans and a `ConcreteCollection` item of the wrong type reject; the
  `TrueLeaf`/`FalseLeaf` opcodes re-serialize as Boolean constants, a non-identity round-trip; `SContext`
  method 11, declared without an IR builder, parses and fails only when evaluated; `Upcast`/`Downcast`
  on a non-numeric input or to a non-numeric type, a pre-v3 `ByIndex` with a `Long` index, a `BlockValue`
  item that is not a `ValDef`, a register id outside 0..9 and a v3 `MethodCall` with no arguments reject,
  while a pre-v3 `Coll[Long](Plus(Int, Long))` parses (the builder upcasts) and a pre-v3 `MethodCall` with
  no arguments re-serializes as a `PropertyCall`; a construction failure rejects even before a read that
  would have degraded the tree, and a soft failure read first (rules 1016, 1017, 1010) degrades the tree before a
  later construction failure — `{Box,Transaction}.tree_parse_acceptance`); failures nested in a Box constant (whose
  registers are read under the enclosing tree's version), count bounds and counts
  that wrap, header bits, root forms, the `85` pair form (a relation's only; after the other two-argument
  opcodes it starts a collection), and the SigmaBoolean conjecture bounds
  (`{Box,Transaction}.tree_{nested_degrade,count_bounds,count_wrap,header_bits,root_forms,bool_pair_form,
  sigmaboolean_bounds}`, `SigmaBoolean.conjecture_bounds`); scorex's `getUShort` outside trees, which
  truncates to 32 bits before its 0..65535 check (a transaction's input, data-input and output counts, a
  proof's length, a box's index, and a collection's length or a BigInt's size in data: 2^32 + k reads as
  k, a non-identity round-trip, and 2^32 + 2^16 rejects — `{Box,Transaction,Constant}.ushort_wrap`);
  extension and register values that are EvaluatedValues but not Constants (a Tuple or collection node,
  whose items are not checked at parse, GroupGenerator, or the TrueLeaf/FalseLeaf opcodes parse; HEIGHT, a
  placeholder or an operation reject; the JVM writes a Constant and a constant Boolean collection back in
  their own forms — `Transaction.extension_evaluated_values`, `{Box,Transaction}.register_evaluated_values`;
  the `wire/v5/authored/` file pins the one pre-v3 difference, an Upcast of a constant written as the
  constant); a `Downcast` or `Upcast` at the root of an extension value rejects at every tree version, while the
  same node as a Tuple's or a collection's item parses, and below tree v3 the strip reaches inside that framing and
  into the item (`Transaction.extension_downcast_values`);
  the reader's scope
  (a block's transactions each parse on a fresh reader, so neither leaked levels nor `ValDef` types
  reach the next transaction, while one transaction's outputs share theirs —
  `BlockTransactions.reader_scope`, `Transaction.valdef_scope`); a tree whose header version is above the
  activated script version (a hard failure, so a size-flagged tree does not degrade: it rejects before its
  constants are read and after the size-bit rule, also when the tree is nested in a Box constant, a register
  or an extension, and when that constant sits inline behind an operand that decides evaluation (`TrueLeaf ||
  …`): the parse reads the whole body, so it reaches the nested tree, while a nested header without the size bit
  degrades the outer tree; under (2, 2) a v3
  tree rejects, in `wire/v5/authored/`; a block section of version 4 rejects such an output and one of
  version 3 takes it, §5 — `{Box,Transaction,BlockTransactions}.tree_version_above_activated`); where a function
  type is read (the TREE half of the pair reads the type code 0x70, from 3; below that the ACTIVATED half picks the
  rule, 1018 from 3 and 1008 below — `Transaction.function_type_version_pairs` in `v4`, `v5` and `v6`, by the
  entry's activated version, and in `any` for (4, 4), a v5 block's pair: `wire/any/` is version-agnostic, as
  `transaction/any/` is; a block section of version 3 refuses one at the parse, while a section of version 4
  reads it at (3, 3) and writes it back at (4, 4) — `BlockTransactions.function_type_versions`); the section's own
  framing (a first value of at most 10,000,000 is a count at block version 1 and above it a marker, written back only
  above version 1; a count of 0 rejects; bytes after the last transaction are ignored —
  `BlockTransactions.section_format_edges`) and the one testnet block, header id `3f5a4acb…9398`, whose transactions
  are read under (1, 1) at block version 4 (`BlockTransactions.testnet_read_context`); the
  creation-height parse bound
  (a box, output, or Box constant created above `Int.MaxValue` — `*.creation_height_int_bound`); the
  writer's range, where the JVM parses the bytes and refuses to write them back (a type variable name of at most
  255 bytes read as a TEXT longer than 255, since a malformed byte becomes the three bytes of U+FFFD: `putUByte`
  refuses its length; in a tree's types, in an output's tree, in a Box held in a register or an extension —
  `{ErgoTree,Transaction}.type_var_name_write_range`); and the static type of `Exponentiate` and `MultiplyGroup`,
  GroupElement whatever their operands (`==` between such a node over an Int or Any-typed left operand and a group
  element is read, and `+ 1` over it is refused by the builder's arithmetic check, a `ConstraintFailed` the size
  flag does not degrade — `{Box,Transaction}.tree_group_node_static_type`). Each bound ships with its accept twin on
  the other side. Beside them,
  `Transaction.context_extension_duplicate_ids` is a non-identity round-trip (§1): the JVM collapses a
  repeated extension id to its last value at its first position, so a runner must re-serialize the
  parsed transaction, not echo its input. `{Box,Transaction}.sized_tree_declared_size` are
  non-identity round-trips too: the JVM ignores a size-flagged tree's declared size when its body
  parses, continues after the bytes the body consumed, and writes the recomputed size.
- **`structural-assert` variant (`santa-wire/v2`)** — parse → emit a canonical structural
  form → compare; catches misparse-that-round-trips. Additive; `santa-wire/v1` stays.
- **Captured + serializer-only conformers** — real testnet `Transaction`/`Header`/box
  captures (the divergence-rich source), and `scorex` / Fleet / wallet runners this tier
  unlocks.

## 7. Worked example

```jsonc
// vector entry (in vectors/wire/v5/vendored/Box.json → entries[…]) — no `expected`
{
  "name": "sbox_minimal",
  "kind": "Box",
  "source": "ergots:fixture-gen/wire",
  "bytes_hex": "c0843d09020101000000000000000000000000000000000000000000000000000000000000000000000000",
  "version": { "activated": 2, "ergoTree": 2 }
}

// the runner's actuals file: { "<name>": { bytes_hex, error }, … }
{
  "sbox_minimal": { "bytes_hex": "c0843d09020101000000000000000000000000000000000000000000000000000000000000000000000000", "error": null }
}
```

The actual's `bytes_hex` equals the entry's `bytes_hex` and `error` is null → **roundtrip
nice**. Had the runner emitted different bytes → **differ** (coal); had its serializer
thrown → `{ bytes_hex: null, error: "errored" }` (coal); had it no `Box` serializer →
`not-implemented` (coal).
