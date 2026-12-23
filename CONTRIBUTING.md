# Contributing to SANTA

The [README](README.md#contributing) says what help is wanted and how a runner joins the board. This file covers the
rules a contribution is held to and the reasons behind them. Most of them come from mistakes SANTA has already made
once.

- [Before you start](#before-you-start)
- [Where expectations come from](#where-expectations-come-from)
- [What makes a vector worth adding](#what-makes-a-vector-worth-adding)
- [Only behaviour the chain can reach](#only-behaviour-the-chain-can-reach)
- [Runners](#runners)
- [Before you open a pull request](#before-you-open-a-pull-request)

## Before you start

- **Open an issue first** for anything larger than a few entries: what you want to pin, and why the corpus misses it.
- **`main` takes changes only through pull requests.** Work on a branch in your fork and open a pull request
  against `main`.

## Where expectations come from

- **The JVM reference is the only oracle.** Every expected output is produced by the reference implementation
  (the pins are in the README), run by a blesser in `jvm-blesser/`. An expectation is never written by hand and
  never taken from another implementation. Inputs from another project's fixtures are welcome (`vendored`), but
  their expectations are derived again through the reference.
- **Vector files are generated.** A blesser is a test suite in `jvm-blesser/`. Running it
  (`sbt "testOnly santa.<suite>"`) puts its inputs through the reference, checks the result (entry names, counts,
  pinned values), and writes the vector file. Some blessers write straight into `vectors/`; others write to a
  staging directory under `jvm-blesser/target/`, and the file is copied in from there. A wire family can come out as
  two files, `<op>` and `<op>_script_refusals` ([contract §1](docs/contract/runner-contract-wire.md#1-what-a-wire-runner-is)):
  copy both. To change an entry, change the blesser or its inputs and bless again; do not edit the JSON.
- **Run only the suites you changed.** A full `sbt test` re-blesses every blesser, and a few of them produce
  different bytes on every run (a fake-PoW chain drawn with random values, a signature with a fresh nonce), so it
  rewrites files you never touched. Don't commit those changes.
- **A hand edit doesn't survive the checks.** A blesser that writes into `vectors/` overwrites it on the next
  bless, `EvalConformanceTest` re-evaluates every committed eval vector through the reference, and on every tier
  the reference's own runner, rudolph, has to grade the committed corpus with no reds.
- **Append, never renumber.** Other projects copy vector files verbatim. New entries go at the end of a file, and
  entry names are unique within it, because results are keyed by name.
- **A new oracle release re-derives everything.** When the reference ships a stable release, the oracle moves to
  it and the whole corpus is blessed again under the new pins. An entry's `blessed_by` names the oracle that first
  blessed it. It is a record of origin, not a sign the entry is stale.

## What makes a vector worth adding

- **A divergence is the point.** A vector that some implementation fails is the suite working. Don't shape a vector
  so the board stays green, and don't leave one out because an implementation fails it.
- **Inputs travel as bytes**, the way a node receives them: the ErgoTree, box, transaction or block section, not a
  JSON rendering of it. A JSON form that passes through a reference writer can come back in canonical encoding,
  which hides exactly the encoding differences a byte vector would catch.
- **A reject vector has to bite.** If it is meant to catch an implementation that accepts too much, the input has to
  be one that implementation would really accept: complete, and valid apart from the one thing under test. An input
  that is also truncated or malformed gets refused for that incidental reason, and since refusals are graded
  coarsely, the lenient implementation goes green. Check that the implementation you expect to diverge is red.
- **State the whole context.** If an entry leaves part of the context unstated, a runner fills it from a template,
  and can pass for the wrong reason. A pass you can't tell from an accident proves nothing.
- **Bound unbounded work.** An entry that makes an implementation do a lot of work goes in a bounded file with
  `limits` ([runner-integration §3a](docs/contract/runner-integration.md#3a-bounded-files)), so a runaway
  implementation loses one entry, not its whole run.

## Only behaviour the chain can reach

Please don't send vectors for behaviour that no consensus path can reach. Vectors like that already in the corpus
are deleted once their unreachability is proven.

### What "reachable" means

A behaviour is reachable when some input drives the reference into it, where the input is either of these:

- **one a node can receive today**: a transaction, a block, a header, from anyone, including an attacker who writes
  the bytes by hand;
- **one the existing chain feeds it**: replaying the chain from genesis validates every historical block again under
  the rules of its own height.

If neither kind of input gets there, the behaviour is unreachable.

### Why unreachable behaviour is left out

- **Conformance means agreeing where agreement can be observed.** What a node produces is verdicts: a block or
  transaction is valid or not, what it costs (which decides whether it fits the limit), and the state digest it
  leaves. If no input can drive the reference into a behaviour, its answer there is never part of any verdict. Two
  implementations that disagree about it agree on every block that exists or can exist. A difference no chain can
  observe is not a divergence. It is just two pieces of code that differ.
- **A vector is a demand on every implementation.** Each one graded against it has to match it or carry a red. For
  unreachable behaviour, that means writing, testing and maintaining code that can never run, or a red that will
  never mean anything. Both cost the implementation something, and neither makes the network safer.
- **A red should mean "this implementation would disagree with the network".** Reds that cannot mean that make the
  board harder to read, and the board is what SANTA delivers.
- **The reference is authoritative where the chain can see it.** Its unreachable branches are leftovers: old code
  kept for historical semantics, or classes nothing constructs. Blessing them would turn an accident of the JVM's
  code base into a specification.

### An example: the semantics below activated version 2

The JVM interpreter still carries the semantics of the 4.x protocol, selected when the activated script version is
below 2 (`VersionContext.isJitActivated`). They include the 4.x `Append`, the 4.x `zip` of collections of unequal
length, the 4.x reading of `xorOf` (true when the collection holds exactly two distinct values), and a 4.x branch of
`substConstants`.

Activated versions 0 and 1 exist only in mainnet blocks 1 to 889,855 (block versions 1 and 2), and no new block
can carry them. So these branches can matter in one place only: replaying history. History doesn't change, so
"does any historical verdict depend on this?" is a question with a definite answer. Two checks answered it:

- **A replay.** A full-validation resync from genesis, by an implementation that did not have these behaviours,
  reached the tip with no failure.
- **A scan.** A replay cannot judge code its own build contains, and the replaying implementation did have the 4.x
  `xorOf`. So the chain was scanned instead: none of the 771,431 distinct trees in the 24,301,259 outputs of blocks
  1 to 889,855 contains an `XorOf` node. Nor does any of the code injected at spend time (through
  `DeserializeContext` or `DeserializeRegister`) in the 74 spends that use it.

So 899 entries were deleted, and implementations can drop that code. That is why the `v4` slot holds so few files.

**One behaviour from the same era stayed.** `sigmaProp(…)` applied to a value that is already a `SigmaProp` passes
it through at activated versions 0 and 1. The same scan found it in 12 pre-activation trees, one of them spent at
height 680,692, so replaying history needs it. Its 18 entries are still in the corpus. The rule is decided by
proof, not by preference.

**It also says what to fix.** At activated versions 2 and 3, a tree's own version does not bring the 4.x readings
back. An implementation that answers `xorOf` the 4.x way for an old tree under a newer activated version is wrong.
Since the 4.x `xorOf` is unreachable at every version, the fix is to delete that code, not to gate it on a version.

### What else the rule covers

- **History-only behaviour**, as above: rules that apply only below a past activation, where history is proven not
  to use them.
- **Dead code in the reference.** The AVL+ library defines the operations `UnknownModification`, `UpdateLongBy` and
  `RemoveIfExists`, but nothing in the shipped reference (`sigma-state`, `ergo-core`) refers to them, so no input
  can produce one.
- **States that cannot enter the chain.** A box whose creating transaction the reference cannot parse never enters
  the UTXO set, so spending it is unreachable. The refusal of the creating transaction is reachable, and that is
  the vector.
- **Code behind an earlier failure.** The reference's equality comparer has a `String` arm, but `String` exists
  only at compile time: nothing produces a string at run time, and asking for one fails first
  (`Unknown type SString`). The arm never runs. The failure is reachable, and that is what a vector pins. In the
  same way, a register can hold a value whose type the type serializer cannot write: the register is valid, but no
  script can name its type to read it.
- **Contexts no chain has.** Block versions start at 1 and rise by one per soft fork, so no transaction is ever
  validated under block version 0, or under a version of 128 and above. Entries for those were deleted.

### What does not count as unreachable

- **"No compiler emits it."** Anyone can write tree bytes by hand and lock a box to them. The box accessors in their
  method-call form (`PropertyCall` 99:2 to 99:6) never come out of a compiler, but the reference evaluates them, so
  they are vectored at full weight. An attacker is part of the threat model.
- **"Only one implementation fails it", "it's hard to bless", or "our API can't express it".** Those are what the
  suite is for. An input an implementation's API cannot represent is graded `not-implemented`, never left out.
- **A rejection.** An input the reference refuses is reachable if anyone can send it. A malformed transaction is an
  input like any other, and its refusal is the expected output. What can be unreachable is what would happen after
  the refusal, such as spending the box it would have created.
- **A suspicion.** Leaving out a vector looks exactly like hiding a divergence, and only the proof tells them apart.
  Until unreachability is proven, the vector stays.

### Proving it

- **Dead code:** search the shipped reference jars (`sigma-state` and `ergo-core`) for fully-qualified class
  references, not bare names. A count of zero is trustworthy, since prefix matching can only inflate a count.
  A nonzero count needs reading. Back it up with the places that construct the class.
- **History-only behaviour:** either a full-validation replay by an implementation without the behaviour, or a scan
  of every tree created up to the activation height plus the code injected into their spends.
- **Types and encodings:** show that the reference's parser refuses every route in.

**If you're unsure,** don't send the vector yet. Open an issue with what you have: the behaviour, and the route you
think reaches it or the reason you think none does. If a route exists, the vector is welcome at full weight.

## Runners

[For implementation maintainers](README.md#for-implementation-maintainers) explains how a runner is built and
graded. Two rules come up in review:

- **A runner never adapts the input to its implementation's API.** For example, it doesn't pad a context of nine
  headers to the ten an API expects. Adapting the input hides the very difference the vector tests.
- **What the implementation cannot express is `not-implemented`, not `errored`.** `errored` says the implementation
  was asked and failed. `not-implemented` says it could not be asked, or that it reports the feature as missing.

## Before you open a pull request

- `./validate` passes: the schemas, the bounded files' limits, and unique entry names.
- If you added or changed vectors: the blesser's suite passes (`sbt "testOnly santa.<suite>"` in `jvm-blesser/`),
  and rudolph grades the corpus with no reds (`SANTA_TX_BLESSER=1 ./conform rudolph`). `SANTA_TX_BLESSER=1` compiles
  the transaction, block, chain and nipopow blessers and rudolph's engines for them. They need `ergo-core` published
  locally, see [Maintaining the corpus](README.md#maintaining-the-corpus).
- If you changed the tooling: `cargo test --workspace` in `tools/` passes. The `tools` workflow runs it on every push.
- The docs match the change: the README's counts and tables, [`docs/corpus.md`](docs/corpus.md) for a new family,
  and the tier's [contract](docs/contract/) for a schema change.
- Commit messages follow the existing style, `<type>(<tier or area>): <what>`: for example
  `feat(wire): the block transactions section parser's edges`.
