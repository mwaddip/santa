//! SANTA schema gate (Rust port of the former schema/validate.py). The schemas are the
//! machine-checkable half of the runner contract (docs/contract/runner-contract.md); this is their
//! regression gate. It (1) builds both schemas (valid Draft 2020-12), (2) validates every committed
//! vector under vectors/eval/ against the vector schema, (2b) checks the taxonomy path agrees with
//! each vector's in-data envelope, and (3) spot-checks the actuals schema's load-bearing asymmetries
//! (cost-as-number, Long-as-string). Exit 0 = all good; non-zero = at least one failure (a CI gate).
use jsonschema::{Registry, Resource, Validator};
use serde_json::{json, Value};
use std::{
    fs,
    path::{Path, PathBuf},
    process::ExitCode,
};

fn load(p: &Path) -> Value {
    let text = fs::read_to_string(p).unwrap_or_else(|e| panic!("read {}: {e}", p.display()));
    serde_json::from_str(&text).unwrap_or_else(|e| panic!("parse {}: {e}", p.display()))
}

fn truncate(s: &str, n: usize) -> String {
    if s.chars().count() <= n {
        s.to_string()
    } else {
        format!("{}…", s.chars().take(n).collect::<String>())
    }
}

/// Recursively collect *.json under `dir`, sorted.
fn json_files(dir: &Path) -> Vec<PathBuf> {
    fn walk(d: &Path, out: &mut Vec<PathBuf>) {
        if let Ok(rd) = fs::read_dir(d) {
            for e in rd.flatten() {
                let p = e.path();
                if p.is_dir() {
                    walk(&p, out);
                } else if p.extension().and_then(|x| x.to_str()) == Some("json") {
                    out.push(p);
                }
            }
        }
    }
    let mut out = Vec::new();
    walk(dir, &mut out);
    out.sort();
    out
}

fn main() -> ExitCode {
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../.."); // tools/validate -> repo root
    let schema_dir = root.join("schema");
    let vec_schema = load(&schema_dir.join("santa-eval.vector.schema.json"));
    let act_schema = load(&schema_dir.join("santa-eval.actuals.schema.json"));
    let mut errs: u32 = 0;

    // 1. Build both validators (compiling a schema validates it as Draft 2020-12). The actuals
    //    schema cross-refs the vector schema's svalue $def, so register the vector schema as a
    //    resource — under its $id and its bare filename (the relative form the $ref uses).
    let vec_validator = jsonschema::validator_for(&vec_schema).expect("vector schema invalid");
    let vec_id = vec_schema["$id"].as_str().expect("vector schema $id");
    // The actuals schema cross-refs the vector schema's svalue $def; register the vector schema in a
    // referencing Registry under its $id so the relative $ref resolves against the actuals base.
    let registry = Registry::new()
        .add(vec_id, Resource::from_contents(vec_schema.clone()))
        .expect("register vector schema")
        .prepare()
        .expect("prepare registry");
    let act_validator = jsonschema::options()
        .with_registry(&registry)
        .build(&act_schema)
        .expect("actuals schema invalid");
    println!("[meta] vector + actuals schemas: built (valid Draft 2020-12)");

    // Wire tier (santa-wire/v1): independent schemas, no cross-ref (hex is inlined).
    let wire_vec_schema = load(&schema_dir.join("santa-wire.vector.schema.json"));
    let wire_act_schema = load(&schema_dir.join("santa-wire.actuals.schema.json"));
    let wire_vec_validator =
        jsonschema::validator_for(&wire_vec_schema).expect("wire vector schema invalid");
    let wire_act_validator =
        jsonschema::validator_for(&wire_act_schema).expect("wire actuals schema invalid");
    println!("[meta] wire vector + actuals schemas: built (valid Draft 2020-12)");

    // AuthDS tier (santa-authds/v1): independent schemas, no cross-ref.
    let authds_vec_schema = load(&schema_dir.join("santa-authds.vector.schema.json"));
    let authds_act_schema = load(&schema_dir.join("santa-authds.actuals.schema.json"));
    let authds_vec_validator =
        jsonschema::validator_for(&authds_vec_schema).expect("authds vector schema invalid");
    let authds_act_validator =
        jsonschema::validator_for(&authds_act_schema).expect("authds actuals schema invalid");
    println!("[meta] authds vector + actuals schemas: built (valid Draft 2020-12)");

    // Transaction tier (santa-transaction/v1): independent schemas, no cross-ref.
    let tx_vec_schema = load(&schema_dir.join("santa-transaction.vector.schema.json"));
    let tx_act_schema = load(&schema_dir.join("santa-transaction.actuals.schema.json"));
    let tx_vec_validator =
        jsonschema::validator_for(&tx_vec_schema).expect("transaction vector schema invalid");
    let tx_act_validator =
        jsonschema::validator_for(&tx_act_schema).expect("transaction actuals schema invalid");
    println!("[meta] transaction vector + actuals schemas: built (valid Draft 2020-12)");

    // Block tier (santa-block/v1): independent schemas, no cross-ref.
    let block_vec_schema = load(&schema_dir.join("santa-block.vector.schema.json"));
    let block_act_schema = load(&schema_dir.join("santa-block.actuals.schema.json"));
    let block_vec_validator =
        jsonschema::validator_for(&block_vec_schema).expect("block vector schema invalid");
    let block_act_validator =
        jsonschema::validator_for(&block_act_schema).expect("block actuals schema invalid");
    println!("[meta] block vector + actuals schemas: built (valid Draft 2020-12)");

    // Chain tier (santa-chain/v1): independent schemas, no cross-ref.
    let chain_vec_schema = load(&schema_dir.join("santa-chain.vector.schema.json"));
    let chain_act_schema = load(&schema_dir.join("santa-chain.actuals.schema.json"));
    let chain_vec_validator =
        jsonschema::validator_for(&chain_vec_schema).expect("chain vector schema invalid");
    let chain_act_validator =
        jsonschema::validator_for(&chain_act_schema).expect("chain actuals schema invalid");
    println!("[meta] chain vector + actuals schemas: built (valid Draft 2020-12)");

    // NiPoPoW tier (santa-nipopow/v1): independent schemas, no cross-ref.
    let nipopow_vec_schema = load(&schema_dir.join("santa-nipopow.vector.schema.json"));
    let nipopow_act_schema = load(&schema_dir.join("santa-nipopow.actuals.schema.json"));
    let nipopow_vec_validator =
        jsonschema::validator_for(&nipopow_vec_schema).expect("nipopow vector schema invalid");
    let nipopow_act_validator =
        jsonschema::validator_for(&nipopow_act_schema).expect("nipopow actuals schema invalid");
    println!("[meta] nipopow vector + actuals schemas: built (valid Draft 2020-12)");

    // 2. Every committed vector validates against the vector schema.
    let files = json_files(&root.join("vectors").join("eval"));
    println!("\n[corpus] validating {} committed vectors:", files.len());
    let mut ok = 0;
    for f in &files {
        let doc = load(f);
        let errors: Vec<_> = vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            ok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[corpus] {ok}/{} valid", files.len());

    errs += path_envelope_guard(&root, &files);
    errs += actuals_guards(&act_validator);

    // Wire corpus: validate every committed wire vector against the wire vector schema.
    let wire_files = json_files(&root.join("vectors").join("wire"));
    println!("\n[wire corpus] validating {} committed wire vectors:", wire_files.len());
    let mut wok = 0;
    for f in &wire_files {
        let doc = load(f);
        let errors: Vec<_> = wire_vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            wok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[wire corpus] {wok}/{} valid", wire_files.len());
    errs += wire_path_guard(&root, &wire_files);
    errs += wire_one_kind_guard(&root, &wire_files);
    errs += wire_script_rule_guard(&root, &wire_files);
    errs += wire_actuals_guards(&wire_act_validator);

    // AuthDS corpus: validate every committed authds vector against the authds vector schema.
    // vectors/authds/ may not exist yet (empty corpus) — json_files handles missing dirs gracefully.
    let authds_files = json_files(&root.join("vectors").join("authds"));
    println!("\n[authds corpus] validating {} committed authds vectors:", authds_files.len());
    let mut aok = 0;
    for f in &authds_files {
        let doc = load(f);
        let errors: Vec<_> = authds_vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            aok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[authds corpus] {aok}/{} valid", authds_files.len());
    errs += authds_path_guard(&root, &authds_files);
    errs += authds_actuals_guards(&authds_act_validator);

    // Transaction corpus: validate every committed transaction vector against the tx vector schema.
    let tx_files = json_files(&root.join("vectors").join("transaction"));
    println!("\n[transaction corpus] validating {} committed transaction vectors:", tx_files.len());
    let mut tok = 0;
    for f in &tx_files {
        let doc = load(f);
        let errors: Vec<_> = tx_vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            tok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[transaction corpus] {tok}/{} valid", tx_files.len());
    errs += tx_path_guard(&root, &tx_files);
    errs += transaction_actuals_guards(&tx_act_validator);

    // Block corpus: validate every committed block vector against the block vector schema.
    let block_files = json_files(&root.join("vectors").join("block"));
    println!("\n[block corpus] validating {} committed block vectors:", block_files.len());
    let mut bok = 0;
    for f in &block_files {
        let doc = load(f);
        let errors: Vec<_> = block_vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            bok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[block corpus] {bok}/{} valid", block_files.len());
    errs += block_path_guard(&root, &block_files);
    errs += block_actuals_guards(&block_act_validator);

    // Chain corpus: validate every committed chain vector against the chain vector schema.
    // vectors/chain/ may not exist yet (empty corpus) — json_files handles missing dirs gracefully.
    let chain_files = json_files(&root.join("vectors").join("chain"));
    println!("\n[chain corpus] validating {} committed chain vectors:", chain_files.len());
    let mut chok = 0;
    for f in &chain_files {
        let doc = load(f);
        let errors: Vec<_> = chain_vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            chok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[chain corpus] {chok}/{} valid", chain_files.len());
    errs += chain_path_guard(&root, &chain_files);
    errs += chain_actuals_guards(&chain_act_validator);

    // NiPoPoW corpus: validate every committed nipopow vector against the nipopow vector schema.
    let nipopow_files = json_files(&root.join("vectors").join("nipopow"));
    println!("\n[nipopow corpus] validating {} committed nipopow vectors:", nipopow_files.len());
    let mut npok = 0;
    for f in &nipopow_files {
        let doc = load(f);
        let errors: Vec<_> = nipopow_vec_validator.iter_errors(&doc).collect();
        if errors.is_empty() {
            npok += 1;
        } else {
            errs += 1;
            println!("  FAIL {}", f.file_name().unwrap().to_string_lossy());
            for e in errors.iter().take(4) {
                println!("      {}", truncate(&e.to_string(), 180));
            }
        }
    }
    println!("[nipopow corpus] {npok}/{} valid", nipopow_files.len());
    errs += nipopow_path_guard(&root, &nipopow_files);
    errs += nipopow_actuals_guards(&nipopow_act_validator);

    errs += grading_guard(&root);

    // Bounded files, every tier: `limits` within the ceilings and exactly one entry (santa_check::limits).
    let grading_file = root.join("vectors").join("grading.json");
    let all: Vec<(PathBuf, Value)> = json_files(&root.join("vectors"))
        .into_iter()
        .filter(|f| f != &grading_file)
        .map(|f| { let d = load(&f); (f, d) })
        .collect();
    errs += limits_guard(&all);
    // Entry names, every tier: unique within a file — a runner answers by name, so a repeated name grades one entry
    // against another's answer.
    errs += entry_names_guard(&all);
    if let Ok(grading) = santa_check::grading::Grading::parse(&load(&grading_file)) {
        errs += grading_label_guard(&all, &grading);
    }

    println!(
        "\n=== {} ===",
        if errs == 0 {
            "ALL CHECKS PASSED".to_string()
        } else {
            format!("{errs} FAILURE(S)")
        }
    );
    if errs == 0 {
        ExitCode::SUCCESS
    } else {
        ExitCode::FAILURE
    }
}

/// Protocol slot -> the `version.activated` values its entries may carry (conform's `VERSIONS`). `v4` is every
/// version below the JIT activation (0 or 1: sigma-state gates only on `activated >= 2` there), `v5` is 2,
/// `v6` is 3. Any other label (including `any`) is not a pinned slot.
fn slot_activated(v: &str) -> Option<&'static [i64]> {
    match v {
        "v4" => Some(&[0, 1]),
        "v5" => Some(&[2]),
        "v6" => Some(&[3]),
        _ => None,
    }
}

/// The names of the entries whose `version.activated` is not one `want` allows (all of them when `want` is None).
fn off_slot<'a>(doc: &'a Value, want: Option<&[i64]>) -> Vec<&'a str> {
    doc["entries"]
        .as_array()
        .map(|es| {
            es.iter()
                .filter(|e| !e["version"]["activated"].as_i64().is_some_and(|a| want.is_some_and(|w| w.contains(&a))))
                .filter_map(|e| e["name"].as_str())
                .collect()
        })
        .unwrap_or_default()
}

/// 2b. The self-describing taxonomy path must agree with the in-data envelope, so the fast
/// path-selector and the self-contained envelope can never silently drift.
fn path_envelope_guard(root: &Path, files: &[PathBuf]) -> u32 {
    let tier_prefix = |t: &str| match t {
        "eval" => Some("santa-eval/"),
        _ => None,
    };
    println!("\n[catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<op>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        match tier_prefix(tier) {
            Some(pfx) if schema.starts_with(pfx) => {}
            _ => {
                g += 1;
                println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
            }
        }
        let source = doc.get("source").and_then(Value::as_str).unwrap_or("");
        let is_authored = source.starts_with("santa:authored");
        if (prov == "authored") != is_authored {
            g += 1;
            println!("  [WRONG] {}: provenance {prov:?} vs source {source:?}", rel.display());
        }
        let want = slot_activated(version);
        let off = off_slot(&doc, want);
        if want.is_none() || !off.is_empty() {
            let head = &off[..off.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: version {version:?} wants activated={want:?}, off: {head:?}", rel.display());
        }
        // Every eval entry carries ergoTree <= activated. The node refuses a tree above its activated version
        // before any reduction (Interpreter.checkSoftForkCondition), and implementations apply that in their
        // verifier, outside the evaluator an eval runner calls: the transaction tier grades it, not this one.
        let above: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| match (e["version"]["ergoTree"].as_i64(), e["version"]["activated"].as_i64()) {
                        (Some(t), Some(a)) => t > a,
                        _ => false,
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !above.is_empty() {
            let head = &above[..above.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: ergoTree above activated (graded at the transaction tier): {head:?}", rel.display());
        }
    }
    if g == 0 {
        println!("  [OK] all {} paths agree with their envelopes", files.len());
    } else {
        println!("  {g} path/envelope mismatch(es)");
    }
    g
}

/// 3. The actuals schema's load-bearing asymmetries must stay enforced.
fn actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        ("success", json!({"x#0": {"value": {"kind": "Int", "value": 6}, "cost": 36, "error": null}}), true),
        ("errored", json!({"x#0": {"value": null, "cost": null, "error": "errored"}}), true),
        ("success w/ string cost rejected", json!({"x#0": {"value": {"kind": "Int", "value": 6}, "cost": "36", "error": null}}), false),
        ("errored w/ non-null cost rejected", json!({"x#0": {"value": null, "cost": 5, "error": "errored"}}), false),
        ("Long as string", json!({"x#0": {"value": {"kind": "Long", "value": "9000000000"}, "cost": 1, "error": null}}), true),
        ("success w/ null cost accepted", json!({"x#0": {"value": {"kind": "Int", "value": 6}, "cost": null, "error": null}}), true),
        ("Long as number rejected", json!({"x#0": {"value": {"kind": "Long", "value": 9000000000i64}, "cost": 1, "error": null}}), false),
        ("Int as string rejected", json!({"x#0": {"value": {"kind": "Int", "value": "42"}, "cost": 1, "error": null}}), false),
        ("panicked carries note", json!({"x#0": {"value": null, "cost": null, "error": "panicked", "note": "boom: unmodeled kind"}}), true),
        ("panicked without note rejected", json!({"x#0": {"value": null, "cost": null, "error": "panicked"}}), false),
        ("note on non-panicked rejected", json!({"x#0": {"value": null, "cost": null, "error": "errored", "note": "x"}}), false),
        ("panicked w/ non-null value rejected", json!({"x#0": {"value": {"kind": "Int", "value": 6}, "cost": null, "error": "panicked", "note": "b"}}), false),
    ];
    println!("\n[actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

/// Wire taxonomy path <-> in-data envelope guard (parallel to path_envelope_guard, wire
/// rules). tier "wire" => schema "santa-wire/"; version per `slot_activated` (v4->0|1, v5->2, v6->3), "any" =>
/// version-agnostic; provenance
/// follows each entry's `source`: framework => vendored, testnet:/santa: => authored, spec => spec.
fn wire_path_guard(root: &Path, files: &[PathBuf]) -> u32 {
    println!("\n[wire catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<op>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        if tier != "wire" || !schema.starts_with("santa-wire/") {
            g += 1;
            println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
        }
        // Provenance follows each entry's `source` (per-entry, so one slice can vendor from
        // several frameworks): a framework source => vendored; testnet:/santa: => authored;
        // sigma-state:/spec: => spec. Every entry's source must agree with the dir.
        let prov_of = |src: &str| -> &'static str {
            if src.starts_with("testnet:") || src.starts_with("santa:") {
                "authored"
            } else if src.starts_with("sigma-state:") || src.starts_with("spec:") {
                "spec"
            } else {
                "vendored"
            }
        };
        let bad_src: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let s = e["source"].as_str().unwrap_or("");
                        s.is_empty() || prov_of(s) != prov.as_str()
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_src.is_empty() {
            let head = &bad_src[..bad_src.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: provenance {prov:?} but entry source(s) disagree: {head:?}", rel.display());
        }
        // version -> activated: v4/v5/v6 pin every entry to their slot's activated versions. "any" is
        // version-agnostic (per-entry activated unconstrained, e.g. activated 4, a v5 block's read context, which
        // has no slot), as in tx_path_guard. Any other version fires [WRONG] unconditionally.
        if version != "any" {
            let want = slot_activated(version);
            let off = off_slot(&doc, want);
            if want.is_none() || !off.is_empty() {
                let head = &off[..off.len().min(3)];
                g += 1;
                println!("  [WRONG] {}: version {version:?} wants activated={want:?}, off: {head:?}", rel.display());
            }
        }
    }
    if g == 0 {
        println!("  [OK] all {} wire paths agree with their envelopes", files.len());
    } else {
        println!("  {g} wire path/envelope mismatch(es)");
    }
    g
}

/// Every wire file holds exactly one kind.
fn wire_one_kind_guard(root: &Path, files: &[PathBuf]) -> u32 {
    println!("\n[wire catalogue] one kind per file:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        if let Err(why) = santa_check::wire::one_kind(&load(f)) {
            g += 1;
            println!("  [WRONG] {}: {why}", f.strip_prefix(&vroot).unwrap().display());
        }
    }
    if g == 0 {
        println!("  [OK] all {} wire files hold one kind", files.len());
    }
    g
}

/// A wire file marked `script_rule` holds refusals only (runner-contract-wire §1).
fn wire_script_rule_guard(root: &Path, files: &[PathBuf]) -> u32 {
    println!("\n[wire catalogue] script_rule files hold refusals only:");
    let vroot = root.join("vectors");
    let mut marked: u32 = 0;
    let mut g: u32 = 0;
    for f in files {
        let doc = load(f);
        if doc["script_rule"].as_bool() != Some(true) {
            continue;
        }
        marked += 1;
        let entries = doc["entries"].as_array().into_iter().flatten();
        let taken: Vec<&str> =
            entries.filter(|e| e["error"] != "errored").map(|e| e["name"].as_str().unwrap_or("(unnamed)")).collect();
        if !taken.is_empty() {
            g += 1;
            println!("  [WRONG] {}: not a refusal: {}", f.strip_prefix(&vroot).unwrap().display(), taken.join(", "));
        }
    }
    if g == 0 {
        println!("  [OK] all {marked} marked wire files hold refusals only");
    }
    g
}

/// Wire actuals asymmetry guards: round-trip-ok carries hex bytes + null error; any tag
/// carries null bytes. (No cost dimension at the wire tier.)
fn wire_actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        ("roundtrip-ok", json!({"e#0": {"bytes_hex": "c0843d", "error": null}}), true),
        ("errored", json!({"e#0": {"bytes_hex": null, "error": "errored"}}), true),
        ("errored carries reason", json!({"e#0": {"bytes_hex": null, "error": "errored", "reason": "codec: bad bytes"}}), true),
        ("not-implemented", json!({"e#0": {"bytes_hex": null, "error": "not-implemented"}}), true),
        ("ok w/ null bytes rejected", json!({"e#0": {"bytes_hex": null, "error": null}}), false),
        ("errored w/ bytes rejected", json!({"e#0": {"bytes_hex": "c0", "error": "errored"}}), false),
        ("upper-case hex rejected", json!({"e#0": {"bytes_hex": "C0", "error": null}}), false),
        ("extra cost field rejected", json!({"e#0": {"bytes_hex": "c0", "error": null, "cost": 1}}), false),
        ("panicked carries note", json!({"e#0": {"bytes_hex": null, "error": "panicked", "note": "boom"}}), true),
        ("panicked without note rejected", json!({"e#0": {"bytes_hex": null, "error": "panicked"}}), false),
        ("note on non-panicked rejected", json!({"e#0": {"bytes_hex": null, "error": "errored", "note": "x"}}), false),
    ];
    println!("\n[wire actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

/// AuthDS taxonomy path <-> in-data envelope guard. Per docs/specs/authds-tier.md, authds
/// vectors live at a single fixed cell: tier "authds" => schema "santa-authds/"; version must
/// be "any" (AVL proofs are not ErgoTree-versioned, unlike eval/wire/tx/block); provenance must
/// be "vendored" (ergots' prover/verifier fixtures: inputs vendored, expectations re-derived
/// through jvm-blesser). Per-entry source must start with the ergots avltree fixture prefix.
/// Structural invariants the schema cannot express (JSON Schema has no cross-array length
/// equality):
///   - avl_prove: payload.gen_proof_after, expected.proofs, and expected.digests must be
///     parallel arrays of the same length.
///   - avl_verify: the operations <-> results arity is conditional on proof_accepted (per
///     docs/specs/authds-tier.md). proof_accepted:true => results.length ==
///     payload.operations.length exactly (the blesser records one entry per operation even after
///     the verifier is poisoned; a short results array means an implementation short-circuited
///     the loop). proof_accepted:false => results must be [] (the blesser does not attempt
///     operations when the proof does not anchor at all; a non-empty results on a rejected proof
///     means operations ran that should not have).
fn authds_path_guard(root: &Path, files: &[PathBuf]) -> u32 {
    println!("\n[authds catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<op>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        if tier != "authds" || !schema.starts_with("santa-authds/") {
            g += 1;
            println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
        }
        // authds is a single fixed cell (not ErgoTree-versioned, single vendored source family):
        // version must be "any", provenance must be "vendored". Unlike wire/tx/block/chain there
        // is no variance to accommodate here.
        if version != "any" {
            g += 1;
            println!("  [WRONG] {}: unknown version label {version:?} (authds is not ErgoTree-versioned; expected 'any')", rel.display());
        }
        if prov != "vendored" {
            g += 1;
            println!("  [WRONG] {}: unknown provenance {prov:?} (expected 'vendored')", rel.display());
        }
        // Per-entry source must start with the ergots avltree fixture prefix (docs/specs/authds-tier.md
        // `## Vectors / taxonomy`: source: "ergots:packages/avltree/test/fixtures/<set>/<name>").
        let bad_src: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let src = e["source"].as_str().unwrap_or("");
                        !src.starts_with("ergots:packages/avltree/test/fixtures/")
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_src.is_empty() {
            let head = &bad_src[..bad_src.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: entry source(s) missing ergots avltree fixture prefix: {head:?}", rel.display());
        }
        // Structural invariant the schema cannot express: avl_prove's gen_proof_after, proofs,
        // and digests are parallel arrays — same length, entry by entry.
        let bad_lengths: Vec<String> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| e["kind"].as_str() == Some("avl_prove"))
                    .filter_map(|e| {
                        let name = e["name"].as_str().unwrap_or("(unnamed)");
                        let gpa = e["payload"]["gen_proof_after"].as_array()?.len();
                        let proofs = e["expected"]["proofs"].as_array()?.len();
                        let digests = e["expected"]["digests"].as_array()?.len();
                        if gpa != proofs || gpa != digests {
                            Some(format!(
                                "{name} (gen_proof_after={gpa}, proofs={proofs}, digests={digests})"
                            ))
                        } else {
                            None
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        if !bad_lengths.is_empty() {
            let head = &bad_lengths[..bad_lengths.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: avl_prove parallel-array length mismatch: {head:?}", rel.display());
        }
        // Structural invariant the schema cannot express (Finding 4, conditional on
        // proof_accepted): avl_verify's operations <-> results arity. proof_accepted:true
        // requires results.length == operations.length exactly; proof_accepted:false requires
        // results == [] (the blesser never attempts operations when the proof itself is rejected).
        let bad_arity: Vec<String> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| e["kind"].as_str() == Some("avl_verify"))
                    .filter_map(|e| {
                        let name = e["name"].as_str().unwrap_or("(unnamed)");
                        let proof_accepted = e["expected"]["proof_accepted"].as_bool()?;
                        let ops = e["payload"]["operations"].as_array()?.len();
                        let results = e["expected"]["results"].as_array()?.len();
                        let ok = if proof_accepted { results == ops } else { results == 0 };
                        if ok {
                            None
                        } else {
                            Some(format!(
                                "{name} (proof_accepted={proof_accepted}, operations={ops}, results={results})"
                            ))
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        if !bad_arity.is_empty() {
            let head = &bad_arity[..bad_arity.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: avl_verify operations/results arity mismatch: {head:?}", rel.display());
        }
    }
    if g == 0 {
        println!("  [OK] all {} authds paths agree with their envelopes", files.len());
    } else {
        println!("  {g} authds path/envelope mismatch(es)");
    }
    g
}

/// AuthDS actuals asymmetry guards: an avl_prove verdict carries proofs+digests (both non-null)
/// + null error; an avl_verify verdict carries proof_accepted+results (both non-null, results may
/// be an empty array) + new_digest_hex present as a key (string OR null are both legitimate
/// values — null means a poisoned verifier or a rejected proof, not an absent field) + null error.
/// Rows carry no kind tag, so the accept shape is keyed off which fields are present, and the
/// union shape (other kind's fields present-and-null) is legal. Any non-null error forces every
/// verdict field, if present, to null. `note` iff error == "panicked" — forbidden even on
/// "errored" (the stricter block/wire idiom; chain's laxer "errored may optionally carry note"
/// does not apply here).
fn authds_actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        // ---- valid cases ----
        ("prove-ok", json!({"p#0": {"proofs": ["aa"], "digests": ["bb"], "error": null}}), true),
        ("verify-ok", json!({"v#0": {"proof_accepted": true, "results": [{"ok": true, "value": "cc"}], "new_digest_hex": "dd", "error": null}}), true),
        ("verify-ok w/ poisoned digest null", json!({"v#0": {"proof_accepted": true, "results": [{"ok": false, "value": null}], "new_digest_hex": null, "error": null}}), true),
        ("verify-ok w/ proof rejected (empty results, null digest)", json!({"v#0": {"proof_accepted": false, "results": [], "new_digest_hex": null, "error": null}}), true),
        ("union shape: prove row w/ other kind's fields null", json!({"p#0": {"proofs": ["aa"], "digests": ["bb"], "proof_accepted": null, "results": null, "new_digest_hex": null, "error": null}}), true),
        ("errored", json!({"p#0": {"error": "errored"}}), true),
        ("not-implemented", json!({"p#0": {"error": "not-implemented"}}), true),
        ("panicked carries note", json!({"p#0": {"error": "panicked", "note": "boom"}}), true),
        // ---- invalid cases ----
        ("empty file rejected", json!({}), false),
        ("empty row rejected", json!({"p#0": {}}), false),
        ("bogus error value rejected", json!({"p#0": {"error": "bogus"}}), false),
        ("errored still carrying proofs/digests rejected", json!({"p#0": {"error": "errored", "proofs": ["aa"], "digests": ["bb"]}}), false),
        ("errored still carrying proof_accepted rejected", json!({"v#0": {"error": "errored", "proof_accepted": true}}), false),
        ("error null w/ zero verdict fields rejected", json!({"p#0": {"error": null}}), false),
        ("error null w/ only proofs (missing digests) rejected", json!({"p#0": {"error": null, "proofs": ["aa"]}}), false),
        ("error null w/ verify fields missing new_digest_hex key rejected", json!({"v#0": {"error": null, "proof_accepted": true, "results": []}}), false),
        ("panicked without note rejected", json!({"p#0": {"error": "panicked"}}), false),
        ("note on success rejected", json!({"p#0": {"proofs": ["aa"], "digests": ["bb"], "error": null, "note": "x"}}), false),
        ("note on errored rejected", json!({"p#0": {"error": "errored", "note": "x"}}), false),
        ("extra unknown field rejected", json!({"p#0": {"proofs": ["aa"], "digests": ["bb"], "error": null, "bogus_field": 1}}), false),
    ];
    println!("\n[authds actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

/// Transaction actuals asymmetry guards: error null => valid non-null (verdict present);
/// any non-null error => valid null; panicked carries note.
fn transaction_actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        // valid cases
        ("accepted", json!({"t#0": {"valid": true, "cost": 1200, "error": null}}), true),
        ("rejected", json!({"t#0": {"valid": false, "cost": null, "error": null}}), true),
        // cost is integer-or-null independent of valid; a clean rejection may carry a non-null cost.
        ("rejected with cost", json!({"t#0": {"valid": false, "cost": 500, "error": null}}), true),
        ("errored", json!({"t#0": {"valid": null, "cost": null, "error": "errored"}}), true),
        ("not-implemented", json!({"t#0": {"valid": null, "cost": null, "error": "not-implemented"}}), true),
        ("panicked carries note", json!({"t#0": {"valid": null, "cost": null, "error": "panicked", "note": "boom"}}), true),
        // invalid: error null AND valid null (no verdict)
        ("error null + valid null rejected", json!({"t#0": {"valid": null, "cost": null, "error": null}}), false),
        // invalid: non-null error AND non-null valid
        ("errored + valid non-null rejected", json!({"t#0": {"valid": false, "cost": null, "error": "errored"}}), false),
        ("panicked + valid non-null rejected", json!({"t#0": {"valid": true, "cost": null, "error": "panicked", "note": "b"}}), false),
        // invalid: cost as string
        ("string cost rejected", json!({"t#0": {"valid": true, "cost": "1200", "error": null}}), false),
        // invalid: panicked without note
        ("panicked without note rejected", json!({"t#0": {"valid": null, "cost": null, "error": "panicked"}}), false),
        // invalid: note on non-panicked
        ("note on non-panicked rejected", json!({"t#0": {"valid": null, "cost": null, "error": "errored", "note": "x"}}), false),
    ];
    println!("\n[transaction actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

/// Block taxonomy path <-> in-data envelope guard. tier "block" => schema "santa-block/";
/// version v6 => activated 3; provenance captured => every entry source starts with "testnet:"
/// AND expected.valid == true; provenance authored => every entry source starts with "santa:".
/// accept arm (valid:true): post_digest non-null AND cost non-null AND reason null.
/// reject arm (valid:false): post_digest null AND cost null AND reason non-null string.
/// block.adProofs.proofBytes must be a non-empty string on every entry.
fn block_path_guard(root: &Path, files: &[PathBuf]) -> u32 {
    let version_activated = |v: &str| match v {
        "v6" => Some(3i64),
        _ => None,
    };
    println!("\n[block catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<op>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        if tier != "block" || !schema.starts_with("santa-block/") {
            g += 1;
            println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
        }
        // version -> activated: unknown version fires [WRONG] unconditionally (mirrors wire/tx).
        let want = version_activated(version);
        let off: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| e["version"]["activated"].as_i64() != want)
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if want.is_none() || !off.is_empty() {
            let head = &off[..off.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: version {version:?} wants activated={want:?}, off: {head:?}", rel.display());
        }
        // Provenance: captured => source starts with "testnet:" AND expected.valid == true.
        // authored => source starts with "santa:".
        // Any other provenance is unknown: report each offending entry.
        let bad_src: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let src = e["source"].as_str().unwrap_or("");
                        match prov.as_str() {
                            "captured" => {
                                let wrong_src = !src.starts_with("testnet:");
                                let wrong_valid = e["expected"]["valid"].as_bool() != Some(true);
                                wrong_src || wrong_valid
                            }
                            "authored" => !src.starts_with("santa:"),
                            _ => true,
                        }
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_src.is_empty() {
            let head = &bad_src[..bad_src.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: provenance {prov:?} but entry source/expected disagree: {head:?}", rel.display());
        }
        // accept arm (valid:true): post_digest non-null AND cost non-null AND reason null.
        // reject arm (valid:false): post_digest null AND cost null AND reason non-null string.
        let bad_shape: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let exp = &e["expected"];
                        match exp["valid"].as_bool() {
                            Some(true) => {
                                exp["post_digest"].is_null()
                                    || exp["cost"].is_null()
                                    || !exp["reason"].is_null()
                            }
                            Some(false) => {
                                !exp["post_digest"].is_null()
                                    || !exp["cost"].is_null()
                                    || exp["reason"].as_str().is_none()
                            }
                            None => false, // schema already rejects this
                        }
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_shape.is_empty() {
            let head = &bad_shape[..bad_shape.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: expected arm shape violation: {head:?}", rel.display());
        }
        // block.adProofs.proofBytes must be a non-empty string on every entry, unless this is the
        // proofless mutation class (where empty encodes "no ADProofs section"). Keyed on the
        // controlled `op` discriminator — NOT on a substring of the free-text `source`, which
        // would exempt anything merely mentioning the word. The schema enforces the same rule
        // (santa-block.vector.schema.json `if`/`else`); this guard is deliberate belt-and-braces.
        let proofless_class = doc.get("op").and_then(Value::as_str) == Some("block:mutation:proofless");
        let bad_proof: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let proof_bytes = e["block"]["adProofs"]["proofBytes"].as_str();
                        proof_bytes.is_none_or(|s| s.is_empty()) && !proofless_class
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_proof.is_empty() {
            let head = &bad_proof[..bad_proof.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: block.adProofs.proofBytes missing or empty: {head:?}", rel.display());
        }
    }
    if g == 0 {
        println!("  [OK] all {} block paths agree with their envelopes", files.len());
    } else {
        println!("  {g} block path/envelope mismatch(es)");
    }
    g
}

/// Block actuals asymmetry guards: error null => valid non-null (verdict present);
/// any non-null error => valid, post_digest, cost all null; panicked carries note.
fn block_actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        // valid cases
        ("accepted", json!({"block__0": {"valid": true, "post_digest": "0000000000000000000000000000000000000000000000000000000000000000ab", "cost": 1200, "error": null}}), true),
        ("rejected", json!({"block__0": {"valid": false, "post_digest": null, "cost": null, "error": null}}), true),
        ("rejected with reason", json!({"block__0": {"valid": false, "post_digest": null, "cost": null, "error": null, "reason": "invalid tx"}}), true),
        ("errored", json!({"block__0": {"valid": null, "post_digest": null, "cost": null, "error": "errored"}}), true),
        ("not-implemented", json!({"block__0": {"valid": null, "post_digest": null, "cost": null, "error": "not-implemented"}}), true),
        ("panicked carries note", json!({"block__0": {"valid": null, "post_digest": null, "cost": null, "error": "panicked", "note": "boom"}}), true),
        // invalid: error null AND valid null (no verdict)
        ("error null + valid null rejected", json!({"block__0": {"valid": null, "post_digest": null, "cost": null, "error": null}}), false),
        // invalid: non-null error AND non-null valid
        ("errored + valid non-null rejected", json!({"block__0": {"valid": false, "post_digest": null, "cost": null, "error": "errored"}}), false),
        ("panicked + valid non-null rejected", json!({"block__0": {"valid": true, "post_digest": null, "cost": null, "error": "panicked", "note": "b"}}), false),
        // invalid: error non-null AND post_digest non-null
        ("errored + post_digest non-null rejected", json!({"block__0": {"valid": null, "post_digest": "0000000000000000000000000000000000000000000000000000000000000000ab", "cost": null, "error": "errored"}}), false),
        // invalid: error non-null AND cost non-null
        ("errored + cost non-null rejected", json!({"block__0": {"valid": null, "post_digest": null, "cost": 500, "error": "errored"}}), false),
        // invalid: cost as string
        ("string cost rejected", json!({"block__0": {"valid": true, "post_digest": "0000000000000000000000000000000000000000000000000000000000000000ab", "cost": "1200", "error": null}}), false),
        // invalid: panicked without note
        ("panicked without note rejected", json!({"block__0": {"valid": null, "post_digest": null, "cost": null, "error": "panicked"}}), false),
        // invalid: note on non-panicked
        ("note on non-panicked rejected", json!({"block__0": {"valid": null, "post_digest": null, "cost": null, "error": "errored", "note": "x"}}), false),
    ];
    println!("\n[block actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

/// Chain taxonomy path <-> in-data envelope guard. tier "chain" => schema "santa-chain/";
/// version ∈ {"v5","v6","any"} (retargeting ⇒ "any"; voting ⇒ "v5"|"v6"); provenance ∈
/// {spec, authored, vendored, captured}. Per-entry kind must be in {retargeting, voting}.
/// Recalculation-point rule: retargeting entry's target_height must satisfy
///   (T - 1) % L == 0
/// where L = eip37_epoch_length if both eip37 settings are present and T >= eip37_activation_height,
/// else epoch_length.
fn chain_path_guard(root: &Path, files: &[PathBuf]) -> u32 {
    let valid_versions: &[&str] = &["v5", "v6", "any"];
    let valid_provenances: &[&str] = &["spec", "authored", "vendored", "captured"];
    println!("\n[chain catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<file>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);

        // Tier must be "chain" and schema must start with "santa-chain/".
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        if tier != "chain" || !schema.starts_with("santa-chain/") {
            g += 1;
            println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
        }

        // Version must be in the known set.
        if !valid_versions.contains(&version.as_str()) {
            g += 1;
            println!("  [WRONG] {}: unknown version label {version:?} (expected v5|v6|any)", rel.display());
        }

        // Provenance must be in the known set.
        if !valid_provenances.contains(&prov.as_str()) {
            g += 1;
            println!("  [WRONG] {}: unknown provenance {prov:?} (expected spec|authored|vendored|captured)", rel.display());
        }

        // Provenance source agreement.
        let bad_src: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let src = e["source"].as_str().unwrap_or("");
                        match prov.as_str() {
                            "captured" => !src.starts_with("testnet:"),
                            "authored" => !src.starts_with("santa:"),
                            // contract §6: no source convention pinned for spec provenance in v1; accept any non-empty source.
                            "spec" => src.is_empty(),
                            "vendored" => false, // vendored sources are unconstrained
                            _ => false,
                        }
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_src.is_empty() {
            let head = &bad_src[..bad_src.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: provenance {prov:?} but entry source(s) disagree: {head:?}", rel.display());
        }

        // Per-entry kind and kind↔version sanity.
        let entries = doc["entries"].as_array();
        let bad_kind: Vec<String> = entries
            .map(|es| {
                es.iter()
                    .filter_map(|e| {
                        let kind = e["kind"].as_str().unwrap_or("");
                        let name = e["name"].as_str().unwrap_or("(unnamed)");
                        match kind {
                            "retargeting" | "header_votes" => {
                                // retargeting / header_votes ⇒ version must be "any"
                                if version != "any" {
                                    Some(format!("{name} ({kind} requires version=any, got {version})"))
                                } else {
                                    None
                                }
                            }
                            "voting" | "fork_vote_gate" => {
                                // voting / fork_vote_gate ⇒ version must be "v5" or "v6"
                                if version != "v5" && version != "v6" {
                                    Some(format!("{name} ({kind} requires version=v5|v6, got {version})"))
                                } else {
                                    None
                                }
                            }
                            other => {
                                Some(format!("{name} (unknown kind {other:?})"))
                            }
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        if !bad_kind.is_empty() {
            let head = &bad_kind[..bad_kind.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: kind/version violation(s): {head:?}", rel.display());
        }

        // Recalculation-point rule: for each retargeting entry,
        // (target_height - 1) % governing_epoch_length == 0.
        let bad_recalc: Vec<String> = entries
            .map(|es| {
                es.iter()
                    .filter_map(|e| {
                        if e["kind"].as_str() != Some("retargeting") {
                            return None;
                        }
                        let name = e["name"].as_str().unwrap_or("(unnamed)");
                        let t = e["payload"]["target_height"].as_i64()?;
                        let settings = &e["settings"];
                        let epoch_length = settings["epoch_length"].as_i64()?;
                        // Governing epoch length: use eip37_epoch_length when both eip37 settings
                        // are present AND target_height >= eip37_activation_height.
                        let governing_l = if let (Some(eip37_act), Some(eip37_l)) = (
                            settings["eip37_activation_height"].as_i64(),
                            settings["eip37_epoch_length"].as_i64(),
                        ) {
                            if t >= eip37_act { eip37_l } else { epoch_length }
                        } else {
                            epoch_length
                        };
                        if governing_l <= 0 {
                            Some(format!("{name} (governing epoch_length={governing_l} is zero/negative — schema-invalid)"))
                        } else if (t - 1) % governing_l != 0 {
                            Some(format!("{name} (target_height={t}, (T-1)%{governing_l}={} != 0)", (t - 1) % governing_l))
                        } else {
                            None
                        }
                    })
                    .collect()
            })
            .unwrap_or_default();
        if !bad_recalc.is_empty() {
            let head = &bad_recalc[..bad_recalc.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: recalculation-point violation(s): {head:?}", rel.display());
        }
    }
    if g == 0 {
        println!("  [OK] all {} chain paths agree with their envelopes", files.len());
    } else {
        println!("  {g} chain path/envelope mismatch(es)");
    }
    g
}

/// Chain actuals asymmetry guards: retargeting ok carries nbits + null error; voting ok carries
/// parameters + activated_update + null error; error non-null => kind-value fields null.
fn chain_actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        // Retargeting: valid verdict
        ("retargeting-ok", json!({"r#0": {"nbits": 84150434, "error": null}}), true),
        // Voting: valid verdict
        ("voting-ok", json!({"v#0": {"parameters": {"table": {"1": 1000000}}, "activated_update": "0000", "error": null}}), true),
        // Union shape: other kind's fields present-and-null is legal
        ("union-retargeting", json!({"r#0": {"nbits": 84150434, "parameters": null, "activated_update": null, "error": null}}), true),
        ("union-voting", json!({"v#0": {"nbits": null, "parameters": {"table": {}}, "activated_update": "0000", "error": null}}), true),
        // Error modes
        ("errored", json!({"r#0": {"nbits": null, "error": "errored"}}), true),
        ("not-implemented", json!({"r#0": {"nbits": null, "error": "not-implemented"}}), true),
        ("panicked carries note", json!({"r#0": {"nbits": null, "error": "panicked", "note": "boom"}}), true),
        // note on errored is explicitly allowed (contract §3)
        ("note on errored is allowed", json!({"r#0": {"nbits": null, "error": "errored", "note": "decode failed: bad bytes"}}), true),
        // voting ok with null activated_update rejected (both parameters AND activated_update required non-null for voting verdict)
        ("voting ok w/ null activated_update rejected", json!({"v#0": {"parameters": {"table": {}}, "activated_update": null, "error": null}}), false),
        // unknown error value rejected
        ("unknown error value rejected", json!({"r#0": {"nbits": null, "error": "unknown-error"}}), false),
        // nbits as string rejected
        ("nbits as string rejected", json!({"r#0": {"nbits": "84150434", "error": null}}), false),
        // parameters as non-object rejected
        ("parameters as string rejected", json!({"v#0": {"parameters": "invalid", "activated_update": "0000", "error": null}}), false),
        // extra unknown field rejected
        ("extra field rejected", json!({"r#0": {"nbits": 84150434, "error": null, "cost": 99}}), false),
        // note forbidden on success (contract §3: note absent for success row)
        ("note on success rejected", json!({"r#0": {"nbits": 84150434, "error": null, "note": "extra"}}), false),
        // note forbidden on not-implemented (contract §3: note absent for not-implemented row)
        ("note on not-implemented rejected", json!({"r#0": {"nbits": null, "error": "not-implemented", "note": "x"}}), false),
    ];
    println!("\n[chain actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

/// Transaction taxonomy path <-> in-data envelope guard. tier "transaction" => schema
/// "santa-transaction/v1"; version per `slot_activated` (v4 => 0|1, v5 => 2, v6 => 3), "any" => version-agnostic
/// (per-entry activated unconstrained, e.g. the block-version edges); provenance captured =>
/// every entry source starts with "testnet:" or "mainnet:" (chain history) AND expected.valid ==
/// true; provenance authored => every entry source starts with "santa:".
fn tx_path_guard(root: &Path, files: &[PathBuf]) -> u32 {
    println!("\n[transaction catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<op>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        if tier != "transaction" || !schema.starts_with("santa-transaction/") {
            g += 1;
            println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
        }
        // version -> activated: v4/v5/v6 pin every entry to their slot's activated versions. "any" is
        // version-agnostic (per-entry activated varies, e.g. the block-version edges span -57..127),
        // so it skips the pin (mirrors chain_path_guard). Any other version fires [WRONG]
        // unconditionally (as wire does).
        if version != "any" {
            let want = slot_activated(version);
            let off = off_slot(&doc, want);
            if want.is_none() || !off.is_empty() {
                let head = &off[..off.len().min(3)];
                g += 1;
                println!("  [WRONG] {}: version {version:?} wants activated={want:?}, off: {head:?}", rel.display());
            }
        }
        // Provenance: captured => source starts with "testnet:" or "mainnet:" AND expected.valid ==
        // true. authored => source starts with "santa:".
        let bad_src: Vec<&str> = doc["entries"]
            .as_array()
            .map(|es| {
                es.iter()
                    .filter(|e| {
                        let src = e["source"].as_str().unwrap_or("");
                        match prov.as_str() {
                            "captured" => {
                                let wrong_src = !(src.starts_with("testnet:") || src.starts_with("mainnet:"));
                                let wrong_valid = e["expected"]["valid"].as_bool() != Some(true);
                                wrong_src || wrong_valid
                            }
                            "authored" => !src.starts_with("santa:"),
                            _ => false,
                        }
                    })
                    .filter_map(|e| e["name"].as_str())
                    .collect()
            })
            .unwrap_or_default();
        if !bad_src.is_empty() {
            let head = &bad_src[..bad_src.len().min(3)];
            g += 1;
            println!("  [WRONG] {}: provenance {prov:?} but entry source/expected disagree: {head:?}", rel.display());
        }
    }
    if g == 0 {
        println!("  [OK] all {} transaction paths agree with their envelopes", files.len());
    } else {
        println!("  {g} transaction path/envelope mismatch(es)");
    }
    g
}

/// NiPoPoW taxonomy path <-> in-data envelope guard. tier "nipopow" => schema "santa-nipopow/";
/// version must be "any" (NiPoPoW proofs are not ErgoTree-versioned); provenance must be
/// "authored" (the only NiPoPoW provenance shipped so far). The `chain` array must be contiguous
/// from height 1 (index i => height i+1) — the parallel-array invariant JSON Schema cannot express.
fn nipopow_path_guard(root: &Path, files: &[PathBuf]) -> u32 {
    println!("\n[nipopow catalogue] path <-> envelope guard:");
    let vroot = root.join("vectors");
    let mut g: u32 = 0;
    for f in files {
        let rel = f.strip_prefix(&vroot).unwrap();
        let parts: Vec<String> = rel
            .components()
            .map(|c| c.as_os_str().to_string_lossy().into_owned())
            .collect();
        if parts.len() != 4 {
            g += 1;
            println!("  [WRONG] {}: not <tier>/<version>/<provenance>/<file>.json", rel.display());
            continue;
        }
        let (tier, version, prov) = (&parts[0], &parts[1], &parts[2]);
        let doc = load(f);
        let schema = doc.get("schema").and_then(Value::as_str).unwrap_or("");
        if tier != "nipopow" || !schema.starts_with("santa-nipopow/") {
            g += 1;
            println!("  [WRONG] {}: schema {schema:?} != tier {tier:?}", rel.display());
        }
        if version != "any" {
            g += 1;
            println!("  [WRONG] {}: nipopow version must be 'any', got {version:?}", rel.display());
        }
        if prov != "authored" {
            g += 1;
            println!("  [WRONG] {}: nipopow provenance must be 'authored', got {prov:?}", rel.display());
        }
        // Chain must be contiguous from height 1.
        if let Some(chain) = doc["chain"].as_array() {
            for (i, h) in chain.iter().enumerate() {
                let height = h["height"].as_i64().unwrap_or(0);
                if height != (i as i64 + 1) {
                    g += 1;
                    println!("  [WRONG] {}: chain[{i}] height={height}, expected {}", rel.display(), i + 1);
                    break;
                }
            }
        }
    }
    if g == 0 {
        println!("  [OK] all {} nipopow paths agree with their envelopes", files.len());
    } else {
        println!("  {g} nipopow path/envelope mismatch(es)");
    }
    g
}

/// NiPoPoW actuals asymmetry guards: interlinks-ok carries interlinks + null error; prove-ok
/// carries proofHex + null error; error non-null forces both verdict fields null; panicked
/// carries note (forbidden elsewhere, mirroring block/wire/authds).
/// A bounded file (top-level `limits`, runner-integration.md §3a) declares a budget within the ceilings (4096 MiB,
/// 60 s) and holds exactly one entry. One `[WRONG]` line per file that does not.
/// The grading rules (`vectors/grading.json`): valid against their schema, parsed by santa-check's interpreter, and
/// a default label for every tier.
fn grading_guard(root: &Path) -> u32 {
    println!("\n[grading] vectors/grading.json:");
    let doc = load(&root.join("vectors").join("grading.json"));
    let schema = load(&root.join("schema").join("santa-grading.schema.json"));
    let validator = jsonschema::validator_for(&schema).expect("grading schema invalid");
    let mut bad = 0;
    for e in validator.iter_errors(&doc) {
        println!("  [WRONG] schema: {e}");
        bad += 1;
    }
    match santa_check::grading::Grading::parse(&doc) {
        Err(e) => {
            println!("  [WRONG] {e}");
            bad += 1;
        }
        Ok(g) => {
            for t in unknown_tier_keys(&g) {
                println!("  [WRONG] tiers: {t:?} is not one of SANTA's tiers");
                bad += 1;
            }
            for t in ["eval", "wire", "transaction", "block", "chain", "authds", "nipopow"] {
                match g.label_for(t, &json!({})) {
                    Ok(l) => println!("  [OK] {t}: {l}"),
                    Err(e) => {
                        println!("  [WRONG] {t}: {e}");
                        bad += 1;
                    }
                }
            }
        }
    }
    bad
}

/// The grading file's `tiers` keys that are not one of SANTA's seven tiers (a typo would otherwise sit unused).
fn unknown_tier_keys(g: &santa_check::grading::Grading) -> Vec<String> {
    const TIERS: [&str; 7] = ["eval", "wire", "transaction", "block", "chain", "authds", "nipopow"];
    g.tiers.keys().filter(|t| !TIERS.contains(&t.as_str())).cloned().collect()
}

/// Every vector file that names a grading label (`grading`) names one `vectors/grading.json` defines.
fn grading_label_guard(docs: &[(PathBuf, Value)], grading: &santa_check::grading::Grading) -> u32 {
    println!("\n[grading] vector files' own labels:");
    let mut bad = 0;
    let mut named = 0;
    for (f, doc) in docs.iter().filter(|(_, d)| d.get("grading").is_some()) {
        named += 1;
        if let Err(e) = grading.label_for("", doc) {
            println!("  [WRONG] {}: {e}", f.display());
            bad += 1;
        }
    }
    println!("[grading] {named} file(s) name a label, {bad} wrong");
    bad
}

fn limits_guard(docs: &[(PathBuf, Value)]) -> u32 {
    println!("\n[limits] bounded-file guard:");
    let mut bad = 0;
    let mut bounded = 0;
    for (f, doc) in docs {
        match santa_check::limits::check_bounded(doc) {
            Ok(None) => {}
            Ok(Some(_)) => bounded += 1,
            Err(e) => {
                bad += 1;
                println!("  [WRONG] {}: {e}", f.display());
            }
        }
    }
    println!("[limits] {bounded} bounded file(s) ok, {bad} wrong");
    bad
}

/// Every vector file's entry names are unique: actuals are keyed by name (runner-integration §3), so a repeated name
/// would grade one entry against another's answer.
fn entry_names_guard(docs: &[(PathBuf, Value)]) -> u32 {
    println!("\n[names] entry-name guard:");
    let mut bad = 0;
    for (f, doc) in docs {
        let mut seen = std::collections::BTreeSet::new();
        let repeated: std::collections::BTreeSet<&str> = doc["entries"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|e| e["name"].as_str())
            .filter(|n| !seen.insert(*n))
            .collect();
        if !repeated.is_empty() {
            bad += 1;
            println!("  [WRONG] {}: entry names used twice: {}", f.display(), repeated.into_iter().collect::<Vec<_>>().join(", "));
        }
    }
    println!("[names] {} file(s), {bad} with a repeated entry name", docs.len());
    bad
}

fn nipopow_actuals_guards(v: &Validator) -> u32 {
    let checks: &[(&str, Value, bool)] = &[
        ("interlinks-ok", json!({"i#0": {"interlinks": [["abababababababababababababababababababababababababababababababab"]], "error": null}}), true),
        ("prove-ok", json!({"p#0": {"proofHex": "aabbccdd", "error": null}}), true),
        ("errored", json!({"p#0": {"error": "errored"}}), true),
        ("not-implemented", json!({"p#0": {"error": "not-implemented"}}), true),
        ("panicked carries note", json!({"p#0": {"error": "panicked", "note": "boom"}}), true),
        ("panicked without note rejected", json!({"p#0": {"error": "panicked"}}), false),
        ("note on success rejected", json!({"p#0": {"proofHex": "aa", "error": null, "note": "x"}}), false),
        ("note on errored rejected", json!({"p#0": {"error": "errored", "note": "x"}}), false),
        ("extra field rejected", json!({"p#0": {"proofHex": "aa", "error": null, "bogus": 1}}), false),
    ];
    println!("\n[nipopow actuals] asymmetry guards:");
    let mut bad: u32 = 0;
    for (label, doc, want) in checks {
        let got = v.is_valid(doc);
        let good = got == *want;
        if !good {
            bad += 1;
        }
        println!("  [{}] {label}: valid={got} (want {want})", if good { "OK" } else { "WRONG" });
    }
    bad
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::Path;

    /// The seven vector schemas carry one `limits` definition, so a bounded file means the same in every tier.
    #[test]
    fn every_vector_schema_carries_the_same_limits_definition() {
        let schema = |t: &str| {
            load(&Path::new(env!("CARGO_MANIFEST_DIR")).join(format!("../../schema/santa-{t}.vector.schema.json")))
        };
        let eval = schema("eval")["properties"]["limits"].clone();
        assert_eq!(eval["required"], json!(["memory_mb", "wall_s"]));
        for t in ["wire", "transaction", "block", "chain", "authds", "nipopow"] {
            assert_eq!(schema(t)["properties"]["limits"], eval, "{t}");
        }
    }

    /// A runner answering a schema it does not know cannot know that tier's actual shape, so `{"error":
    /// "not-implemented"}` alone is an actual in every tier (runner-integration §3). The bare form is closed and
    /// is for not-implemented only: a bare `errored` stays refused where the tier's result requires more.
    #[test]
    fn every_actuals_schema_admits_the_tier_neutral_not_implemented() {
        let dir = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../schema");
        let vec_schema = load(&dir.join("santa-eval.vector.schema.json"));
        let registry = Registry::new()
            .add(vec_schema["$id"].as_str().expect("vector schema $id"), Resource::from_contents(vec_schema.clone()))
            .expect("register vector schema")
            .prepare()
            .expect("prepare registry");
        for t in ["eval", "wire", "transaction", "block", "chain", "authds", "nipopow"] {
            let v = jsonschema::options()
                .with_registry(&registry)
                .build(&load(&dir.join(format!("santa-{t}.actuals.schema.json"))))
                .unwrap_or_else(|e| panic!("{t} actuals schema invalid: {e}"));
            assert!(v.is_valid(&json!({"x#0": {"error": "not-implemented"}})), "{t}: the bare not-implemented");
            assert!(
                !v.is_valid(&json!({"x#0": {"error": "not-implemented", "extra": 1}})),
                "{t}: the bare form is closed"
            );
        }
        for t in ["eval", "wire", "transaction", "block"] {
            let v = jsonschema::options()
                .with_registry(&registry)
                .build(&load(&dir.join(format!("santa-{t}.actuals.schema.json"))))
                .unwrap_or_else(|e| panic!("{t} actuals schema invalid: {e}"));
            assert!(!v.is_valid(&json!({"x#0": {"error": "errored"}})), "{t}: a bare errored");
        }
    }

    #[test]
    fn entry_names_guard_counts_each_file_with_a_repeated_name() {
        let doc = |names: &[&str]| json!({ "entries": names.iter().map(|n| json!({ "name": n })).collect::<Vec<_>>() });
        let docs = vec![
            (PathBuf::from("ok.json"), doc(&["a", "b", "c"])),
            (PathBuf::from("twice.json"), doc(&["a", "b", "a"])),
            (PathBuf::from("thrice.json"), doc(&["x", "x", "x"])),
            (PathBuf::from("empty.json"), doc(&[])),
        ];
        assert_eq!(entry_names_guard(&docs), 2);
    }

    #[test]
    fn limits_guard_counts_each_bad_bounded_file() {
        let doc = |limits: Option<Value>, n: usize| {
            let mut d = json!({ "entries": vec![json!({}); n] });
            if let Some(l) = limits {
                d["limits"] = l;
            }
            d
        };
        let ok = json!({ "memory_mb": 1024, "wall_s": 10 });
        let docs = vec![
            (PathBuf::from("ok.json"), doc(Some(ok.clone()), 1)),
            (PathBuf::from("two.json"), doc(Some(ok), 2)),
            (PathBuf::from("over.json"), doc(Some(json!({ "memory_mb": 4097, "wall_s": 10 })), 1)),
            (PathBuf::from("ordinary.json"), doc(None, 3)),
        ];
        assert_eq!(limits_guard(&docs), 2);
    }

    /// One eval file under vectors/eval/<version>/authored/, entries at the given (activated, ergoTree) pairs.
    fn eval_guard_on(version: &str, versions: &[(i64, i64)], tag: &str) -> u32 {
        let tmp = std::env::temp_dir().join(format!("santa-test-eval-{tag}-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("eval").join(version).join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let entries: Vec<Value> = versions.iter().enumerate().map(|(i, (a, t))| json!({
            "name": format!("e#{i}"), "tree_bytes_hex": "00d10101",
            "version": { "activated": a, "ergoTree": t },
            "expected": { "value": null, "cost": null, "error": "errored" }
        })).collect();
        let doc = json!({ "schema": "santa-eval/v2", "op": "t", "source": "santa:authored-test", "entries": entries });
        let fpath = vdir.join("t.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = path_envelope_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        bad
    }

    /// v4 is everything below the JIT activation: its entries carry activated 0 or 1, nothing else; v5 stays 2.
    #[test]
    fn eval_path_guard_v4_is_activated_0_or_1() {
        assert_eq!(eval_guard_on("v4", &[(0, 0), (1, 0), (0, 0)], "v4ok"), 0);
        assert!(eval_guard_on("v4", &[(0, 0), (2, 0)], "v4two") > 0, "activated 2 under v4 must fire");
        assert!(eval_guard_on("v5", &[(1, 0)], "v5one") > 0, "activated 1 under v5 must fire");
        assert_eq!(eval_guard_on("v5", &[(2, 0)], "v5ok"), 0);
        assert!(eval_guard_on("v3", &[(0, 0)], "v3") > 0, "an unknown slot must fire");
    }

    /// No eval entry carries a tree above its activated version, at any slot: that refusal is the node's verifier
    /// (checkSoftForkCondition), graded at the transaction tier.
    #[test]
    fn eval_path_guard_refuses_a_tree_above_its_activated_version() {
        assert_eq!(eval_guard_on("v4", &[(1, 1), (1, 0), (0, 0)], "eqok"), 0);
        assert!(eval_guard_on("v4", &[(0, 1)], "v4above") > 0, "tree v1 at activated 0 must fire");
        assert!(eval_guard_on("v5", &[(2, 3)], "v5above") > 0, "tree v3 at activated 2 must fire");
        assert_eq!(eval_guard_on("v6", &[(3, 3), (3, 0)], "v6ok"), 0);
    }

    #[test]
    fn slot_activated_matches_conform_versions() {
        assert_eq!(slot_activated("v4"), Some(&[0i64, 1][..]));
        assert_eq!(slot_activated("v5"), Some(&[2i64][..]));
        assert_eq!(slot_activated("v6"), Some(&[3i64][..]));
        assert_eq!(slot_activated("any"), None);
    }

    fn schema_dir() -> std::path::PathBuf {
        Path::new(env!("CARGO_MANIFEST_DIR")).join("../..").join("schema")
    }

    fn tx_vec_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-transaction.vector.schema.json"));
        jsonschema::validator_for(&schema).expect("tx vector schema invalid")
    }

    fn tx_act_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-transaction.actuals.schema.json"));
        jsonschema::validator_for(&schema).expect("tx actuals schema invalid")
    }

    /// A santa-transaction/v1 entry in the schema's current shape: the transaction, its boxes and
    /// its headers travel as BYTES (since 2026-06-16). The schema checks those fields' SHAPE
    /// (lower-case whole-byte hex), never their content, so the hex here is filler.
    fn minimal_tx_entry(source: &str, valid: bool, reason: Option<&str>) -> Value {
        json!({
            "name": "test-entry",
            "source": source,
            "tx_bytes_hex": "ab".repeat(48),
            "input_boxes_hex": ["cd".repeat(40)],
            "data_input_boxes_hex": [],
            "headers_hex": [],
            "preHeader": {
                "version": 4,
                "parentId": "11".repeat(32),
                "timestamp": "1690001200000",
                "nBits": 117440512,
                "height": 100,
                "minerPk": "0279be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798",
                "votes": "000000"
            },
            "parameters": {
                "maxBlockCost": 1000000, "storageFeeFactor": 1250000, "minValuePerByte": 360,
                "inputCost": 2000, "dataInputCost": 100, "outputCost": 100, "tokenAccessCost": 100
            },
            "context": { "height": 100 },
            "version": { "activated": 3, "ergoTree": 1 },
            "expected": {
                "valid": valid,
                "cost": if valid { json!(1000) } else { json!(null) },
                "reason": reason.map(|r| json!(r)).unwrap_or(json!(null))
            }
        })
    }

    fn minimal_tx_vector(source: &str, valid: bool, reason: Option<&str>) -> Value {
        json!({
            "schema": "santa-transaction/v1",
            "op": "test-op",
            "blessed_by": "test",
            "entries": [minimal_tx_entry(source, valid, reason)]
        })
    }

    /// A well-formed santa-transaction/v1 vector passes the transaction schema guard.
    #[test]
    fn tx_vector_well_formed_passes() {
        let v = tx_vec_validator();
        let doc = minimal_tx_vector("testnet:chain-xyz", true, None);
        assert!(v.is_valid(&doc), "well-formed tx vector should pass schema");
    }

    /// valid:true with a non-null reason must be rejected by the vector schema.
    #[test]
    fn tx_vector_valid_true_with_reason_fails() {
        let v = tx_vec_validator();
        // The same document without the defect must pass, or this test proves nothing: while the
        // fixture kept the pre-bytes JSON shape, it went green on the stale fields, not on this rule.
        assert!(v.is_valid(&minimal_tx_vector("testnet:chain-xyz", true, None)));
        let doc = minimal_tx_vector("testnet:chain-xyz", true, Some("spurious reason"));
        assert!(!v.is_valid(&doc), "valid:true + non-null reason must fail schema");
    }

    /// The transaction travels as BYTES. The node-API JSON form it had until 2026-06-16 must fail:
    /// the bytes keep a context extension's wire order, which a JSON object key-reorders.
    #[test]
    fn tx_vector_node_api_json_fails_the_schema() {
        let v = tx_vec_validator();
        let mut doc = minimal_tx_vector("testnet:chain-xyz", true, None);
        let entry = doc["entries"][0].as_object_mut().unwrap();
        entry.remove("tx_bytes_hex");
        entry.insert("tx".into(), json!({ "id": "ab".repeat(32), "inputs": [], "dataInputs": [], "outputs": [] }));
        assert!(!v.is_valid(&doc), "a node-API JSON tx in place of tx_bytes_hex must fail the tx schema");
        let mut doc = minimal_tx_vector("testnet:chain-xyz", true, None);
        doc["entries"][0]["tx_bytes_hex"] = json!("ABCD");
        assert!(!v.is_valid(&doc), "upper-case hex must fail");
        doc["entries"][0]["tx_bytes_hex"] = json!("abc");
        assert!(!v.is_valid(&doc), "an odd-length hex must fail");
    }

    /// Actuals: error null AND valid null — no verdict — must fail.
    #[test]
    fn tx_actuals_error_null_valid_null_fails() {
        let v = tx_act_validator();
        let doc = json!({"t#0": {"valid": null, "cost": null, "error": null}});
        assert!(!v.is_valid(&doc), "error:null + valid:null must fail actuals schema");
    }

    /// Actuals: non-null error ("errored") with valid:false — must fail (error non-null => valid null).
    #[test]
    fn tx_actuals_errored_with_valid_false_fails() {
        let v = tx_act_validator();
        let doc = json!({"t#0": {"valid": false, "cost": null, "error": "errored"}});
        assert!(!v.is_valid(&doc), "error:errored + valid:false must fail actuals schema");
    }

    /// transaction_actuals_guards returns 0 failures against the real schema.
    #[test]
    fn tx_actuals_guards_all_pass() {
        let schema = load(&schema_dir().join("santa-transaction.actuals.schema.json"));
        let v = jsonschema::validator_for(&schema).expect("tx actuals schema invalid");
        let bad = transaction_actuals_guards(&v);
        assert_eq!(bad, 0, "transaction_actuals_guards should report 0 failures");
    }

    /// tx_path_guard on an empty file list is a no-op (returns 0).
    #[test]
    fn tx_path_guard_empty_tree_ok() {
        let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../.."); // tools/validate -> repo root
        let bad = tx_path_guard(&root, &[]);
        assert_eq!(bad, 0, "empty tx tree must not produce path-guard failures");
    }

    /// A wire vector file under `wire/<version>/authored/`, one entry at `activated`, written to a temp tree.
    fn wire_tree(tag: &str, version: &str, activated: i64) -> (std::path::PathBuf, std::path::PathBuf) {
        let tmp = std::env::temp_dir().join(format!("santa-wire-{tag}-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("wire").join(version).join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = json!({
            "schema": "santa-wire/v1",
            "op": "Transaction.test",
            "blessed_by": "test",
            "entries": [{
                "name": "test-entry#0", "kind": "Transaction", "source": "santa:test", "bytes_hex": "00",
                "version": { "activated": activated, "ergoTree": activated }
            }]
        });
        let fpath = vdir.join("Transaction.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        (tmp, fpath)
    }

    /// wire/any/ is version-agnostic, as transaction/any/ is: an entry at activated 4 (a v5 block's read context, which
    /// has no slot) is accepted there.
    #[test]
    fn wire_path_guard_any_is_version_agnostic() {
        let (tmp, f) = wire_tree("any", "any", 4);
        let bad = wire_path_guard(&tmp, &[f]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(bad, 0, "wire/any/ must accept an entry at any activated version");
    }

    /// An unknown wire version directory still fires [WRONG].
    #[test]
    fn wire_path_guard_unknown_version_fires_wrong() {
        let (tmp, f) = wire_tree("v7", "v7", 3);
        let bad = wire_path_guard(&tmp, &[f]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "unknown version directory v7 must fire at least one [WRONG]");
    }

    #[test]
    fn wire_vector_schema_admits_boolean_script_rule() {
        let schema = load(&schema_dir().join("santa-wire.vector.schema.json"));
        let v = jsonschema::validator_for(&schema).expect("wire vector schema invalid");
        let base = |script_rule: Option<Value>| {
            let mut d = json!({
                "schema": "santa-wire/v1",
                "op": "Box.test",
                "blessed_by": "test",
                "entries": [{
                    "name": "e#0", "kind": "Box", "source": "santa:test", "bytes_hex": "00",
                    "error": "errored", "version": { "activated": 3, "ergoTree": 3 }
                }]
            });
            if let Some(sr) = script_rule {
                d["script_rule"] = sr;
            }
            d
        };
        assert!(v.is_valid(&base(None)));
        assert!(v.is_valid(&base(Some(json!(true)))));
        assert!(v.is_valid(&base(Some(json!(false)))));
        assert!(!v.is_valid(&base(Some(json!("true")))));
    }

    #[test]
    fn wire_script_rule_guard_requires_only_refusals() {
        let tmp = std::env::temp_dir().join(format!("santa-wire-script-rule-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("wire").join("v6").join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let write = |name: &str, script_rule: Option<bool>, errors: &[Option<&str>]| -> PathBuf {
            let entries: Vec<Value> = errors
                .iter()
                .enumerate()
                .map(|(i, err)| {
                    let mut e = json!({
                        "name": format!("e#{i}"), "kind": "Box", "source": "santa:test", "bytes_hex": "00",
                        "version": { "activated": 3, "ergoTree": 3 }
                    });
                    if let Some(tag) = err {
                        e["error"] = json!(tag);
                    }
                    e
                })
                .collect();
            let mut doc = json!({ "schema": "santa-wire/v1", "op": name, "blessed_by": "test", "entries": entries });
            if let Some(sr) = script_rule {
                doc["script_rule"] = json!(sr);
            }
            let p = vdir.join(name);
            fs::write(&p, doc.to_string()).unwrap();
            p
        };
        let ok_marked = write("Box.refusals.json", Some(true), &[Some("errored"), Some("errored")]);
        let ok_false = write("Box.false.json", Some(false), &[None]);
        let ok_absent = write("Box.absent.json", None, &[None]);
        let bad_accept = write("Box.accept.json", Some(true), &[Some("errored"), None]);
        assert_eq!(wire_script_rule_guard(&tmp, &[ok_marked.clone(), ok_false, ok_absent]), 0);
        assert_eq!(wire_script_rule_guard(&tmp, &[ok_marked, bad_accept]), 1);
        let _ = fs::remove_dir_all(&tmp);
    }

    /// tx_path_guard fires [WRONG] for an unrecognized version directory (e.g. v7), mirroring
    /// wire_path_guard's unconditional unknown-version rejection.
    #[test]
    fn tx_path_guard_unknown_version_fires_wrong() {
        // Build a temp vectors/transaction/v7/authored/box-test.json tree.
        let tmp = std::env::temp_dir().join(format!("santa-test-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("transaction").join("v7").join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        // A well-formed vector whose entry has activated=3 (valid for v6) but filed under v7.
        let doc = json!({
            "schema": "santa-transaction/v1",
            "op": "test-op",
            "blessed_by": "test",
            "entries": [{
                "name": "test-entry",
                "source": "santa:authored",
                "tx": { "id": "abc", "inputs": [], "dataInputs": [], "outputs": [] },
                "inputBoxes": [{}],
                "dataInputBoxes": [],
                "context": { "height": 100 },
                "version": { "activated": 3, "ergoTree": 1 },
                "expected": { "valid": true, "cost": 1000, "reason": null }
            }]
        });
        let fpath = vdir.join("box-test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = tx_path_guard(&tmp, &[fpath]);
        // Clean up regardless.
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "unknown version directory v7 must fire at least one [WRONG]");
    }

    /// Mainnet history under v5: a `mainnet:` captured entry with activated 2 is accepted; an
    /// unknown source prefix under captured still fires.
    #[test]
    fn tx_path_guard_mainnet_captured_under_v5() {
        let tmp = std::env::temp_dir().join(format!("santa-test-mainnet-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("transaction").join("v5").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = |source: &str| json!({
            "schema": "santa-transaction/v1", "op": "test-op", "blessed_by": "test",
            "entries": [{ "name": "e", "source": source,
                          "version": { "activated": 2, "ergoTree": 2 },
                          "expected": { "valid": true, "cost": 1000, "reason": null } }]
        });
        let good = vdir.join("good.json");
        fs::write(&good, serde_json::to_string(&doc("mainnet:rent-s1@1051232:3d89")).unwrap()).unwrap();
        let bad = vdir.join("bad.json");
        fs::write(&bad, serde_json::to_string(&doc("explorer:rent@1")).unwrap()).unwrap();
        let g_good = tx_path_guard(&tmp, &[good]);
        let g_bad = tx_path_guard(&tmp, &[bad]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(g_good, 0, "a mainnet: captured entry under v5 (activated 2) must pass");
        assert!(g_bad > 0, "a captured entry with an unknown source prefix must fire");
    }

    // ── Chain tier tests ─────────────────────────────────────────────────────────

    fn chain_vec_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-chain.vector.schema.json"));
        jsonschema::validator_for(&schema).expect("chain vector schema invalid")
    }

    /// Minimal well-formed retargeting vector (filed under chain/any/captured/).
    fn minimal_retargeting_vector() -> Value {
        json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "retargeting-test-001",
                "source": "testnet:testnet-retarget@393601",
                "kind": "retargeting",
                "settings": {
                    "epoch_length": 128,
                    "use_last_epochs": 8,
                    "block_interval_ms": 45000,
                    "initial_nbits": 16842752
                },
                "payload": {
                    "target_height": 393601,
                    "anchor_headers": [
                        { "height": 393473, "nBits": 84128203, "timestamp": 1781000000000i64, "parentId": "0000000000000000000000000000000000000000000000000000000000000000aa" }
                    ]
                },
                "expected": { "nbits": 84150434 }
            }]
        })
    }

    /// A well-formed retargeting vector validates against the chain schema AND chain_path_guard
    /// returns 0 when filed under chain/any/captured/.
    #[test]
    fn chain_vector_well_formed_passes() {
        let v = chain_vec_validator();
        let doc = minimal_retargeting_vector();
        assert!(v.is_valid(&doc), "well-formed chain retargeting vector should pass schema");

        let tmp = std::env::temp_dir().join(format!("santa-chain-test-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let fpath = vdir.join("Retargeting.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(bad, 0, "well-formed retargeting under chain/any/captured/ must have 0 path-guard failures");
    }

    /// chain_path_guard fires [WRONG] for an unknown version label (e.g. v9).
    #[test]
    fn chain_path_guard_bad_version_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-badver-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("v9").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = minimal_retargeting_vector();
        let fpath = vdir.join("Retargeting.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "version v9 must fire at least one [WRONG]");
    }

    /// chain_path_guard accepts the "any" version label without complaint.
    #[test]
    fn chain_path_guard_any_is_legal() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-any-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = minimal_retargeting_vector();
        let fpath = vdir.join("Retargeting.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(bad, 0, "version 'any' must be accepted without [WRONG]");
    }

    /// chain_path_guard fires [WRONG] for an unknown kind (e.g. "mining").
    #[test]
    fn chain_path_guard_unknown_kind_fires_wrong() {
        let v = chain_vec_validator();
        let doc = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "bad-kind",
                "source": "testnet:x",
                "kind": "mining",
                "settings": {},
                "payload": {},
                "expected": {}
            }]
        });
        // Schema itself should reject "mining" kind.
        assert!(!v.is_valid(&doc), "kind:mining must fail schema validation");

        // AND: chain_path_guard's `other =>` arm (~:746-748) must fire [WRONG] when the guard
        // is handed a "mining" entry — so break-the-arm stays visibly red.
        let tmp = std::env::temp_dir().join(format!("santa-chain-badkind-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let fpath = vdir.join("Mining.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "kind:mining must fire at least one [WRONG] in chain_path_guard (other=> arm covered)");
    }

    /// kind↔version sanity: voting entry under "any" fires [WRONG].
    #[test]
    fn chain_path_guard_kind_version_sanity() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-kvsanity-{}", std::process::id()));
        // voting under "any" must fire WRONG
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "voting-under-any",
                "source": "testnet:x",
                "kind": "voting",
                "settings": { "voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32 },
                "payload": {
                    "boundary_height": 256,
                    "current_parameters": { "table": { "1": 1000000 } },
                    "vote_stream": [],
                    "boundary_votes": "000000",
                    "proposed_update": "0000"
                },
                "expected": {
                    "parameters": { "table": { "1": 1000000 } },
                    "activated_update": "0000"
                }
            }]
        });
        let fpath = vdir.join("Voting.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "voting under 'any' must fire [WRONG] (kind↔version sanity)");
    }

    /// kind↔version sanity: fork_vote_gate under "any" fires [WRONG]; under "v6" passes.
    #[test]
    fn chain_path_guard_fork_vote_gate_kind_version_sanity() {
        // fork_vote_gate under "any" must fire WRONG
        let tmp = std::env::temp_dir().join(format!("santa-chain-gate-kvsanity-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "gate-under-any",
                "source": "santa:fork_vote_gate:test",
                "kind": "fork_vote_gate",
                "settings": { "voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32, "version2_activation_height": 417792 },
                "payload": { "height": 6655, "header_votes": "780000", "current_parameters": { "table": { "1": 1250000 } } },
                "expected": { "valid": true }
            }]
        });
        let fpath = vdir.join("Gate.any.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "fork_vote_gate under 'any' must fire [WRONG] (kind↔version sanity)");

        // fork_vote_gate under "v6" must pass
        let tmp2 = std::env::temp_dir().join(format!("santa-chain-gate-v6-{}", std::process::id()));
        let vdir2 = tmp2.join("vectors").join("chain").join("v6").join("authored");
        fs::create_dir_all(&vdir2).expect("create temp dir");
        let fpath2 = vdir2.join("Gate.v6.json");
        fs::write(&fpath2, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad2 = chain_path_guard(&tmp2, &[fpath2]);
        let _ = fs::remove_dir_all(&tmp2);
        assert_eq!(bad2, 0, "fork_vote_gate under chain/v6/authored/ must PASS chain_path_guard");
    }

    /// Voting accept arm: a well-formed voting entry under chain/v5/captured/ passes chain_path_guard (bad==0).
    #[test]
    fn chain_path_guard_voting_under_v5_passes() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-v5voting-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("v5").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "voting-under-v5",
                "source": "testnet:x",
                "kind": "voting",
                "settings": { "voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32 },
                "payload": {
                    "boundary_height": 256,
                    "current_parameters": { "table": { "1": 1000000 } },
                    "vote_stream": [],
                    "boundary_votes": "000000",
                    "proposed_update": "0000"
                },
                "expected": {
                    "parameters": { "table": { "1": 1000000 } },
                    "activated_update": "0000"
                }
            }]
        });
        let fpath = vdir.join("Voting.v5.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(bad, 0, "voting under chain/v5/captured/ must PASS chain_path_guard (bad==0)");
    }

    /// recalculation-point rule: a retargeting entry whose target_height is NOT a recalculation
    /// point fires [WRONG].
    #[test]
    fn chain_path_guard_midepoch_target_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-midepoch-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        // epoch_length=128 => recalc when (T-1)%128==0, i.e. T=129,257,...
        // target_height=393602 => (393602-1)%128 = 393601%128 = 1 != 0 => NOT a recalc point
        let doc = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "midepoch-target",
                "source": "testnet:x",
                "kind": "retargeting",
                "settings": {
                    "epoch_length": 128,
                    "use_last_epochs": 8,
                    "block_interval_ms": 45000,
                    "initial_nbits": 16842752
                },
                "payload": {
                    "target_height": 393602,
                    "anchor_headers": [
                        { "height": 393473, "nBits": 84128203, "timestamp": 1781000000000i64, "parentId": "0000000000000000000000000000000000000000000000000000000000000000aa" }
                    ]
                },
                "expected": { "nbits": 84150434 }
            }]
        });
        let fpath = vdir.join("Retargeting.midepoch.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "mid-epoch target_height must fire [WRONG] (recalculation-point rule)");
    }

    /// chain_actuals_guards returns 0 failures against the real schema.
    #[test]
    fn chain_actuals_guards_all_pass() {
        let schema = load(&schema_dir().join("santa-chain.actuals.schema.json"));
        let v = jsonschema::validator_for(&schema).expect("chain actuals schema invalid");
        let bad = chain_actuals_guards(&v);
        assert_eq!(bad, 0, "chain_actuals_guards should report 0 failures");
    }

    fn chain_act_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-chain.actuals.schema.json"));
        jsonschema::validator_for(&schema).expect("chain actuals schema invalid")
    }

    /// Actuals: panicked without note must be rejected (contract §3: note required with panicked).
    #[test]
    fn chain_actuals_panicked_without_note_rejected() {
        let v = chain_act_validator();
        let doc = json!({"r#0": {"nbits": null, "error": "panicked"}});
        assert!(!v.is_valid(&doc), "panicked without note must be rejected by chain actuals schema");
    }

    /// Actuals: value field non-null with non-null error must be rejected (contract §3: value null iff error non-null).
    #[test]
    fn chain_actuals_value_with_error_rejected() {
        let v = chain_act_validator();
        // nbits non-null while error is "errored"
        let doc = json!({"r#0": {"nbits": 84150434, "error": "errored"}});
        assert!(!v.is_valid(&doc), "nbits non-null with error:errored must be rejected by chain actuals schema");
        // parameters non-null while error is "not-implemented"
        let doc2 = json!({"v#0": {"parameters": {"table": {"1": 1000000}}, "activated_update": "0000", "error": "not-implemented"}});
        assert!(!v.is_valid(&doc2), "parameters/activated_update non-null with error:not-implemented must be rejected");
    }

    /// Actuals: empty file (zero entries) must be rejected (contract §3: minProperties 1).
    #[test]
    fn chain_actuals_empty_file_rejected() {
        let v = chain_act_validator();
        let doc = json!({});
        assert!(!v.is_valid(&doc), "empty actuals file must be rejected (minProperties 1)");
    }

    /// EIP-37 L-branch guard: eip37 pair present, T >= eip37_activation_height, (T-1) % eip37_epoch_length == 0
    /// but (T-1) % epoch_length != 0 => PASSES (eip37 L governs).
    /// Mirrored case below activation => WRONG (eip37 arm not active, classic L governs and (T-1)%L != 0).
    #[test]
    fn chain_path_guard_eip37_governing_length() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-eip37-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");

        // Constants: T=844929, eip37_activation_height=844673, eip37_epoch_length=128, epoch_length=1024.
        // (T-1)=844928: 844928=128·6601 ⇒ eip37-L hit (eip37 arm governs since T≥844673).
        // 844928%1024=128 ≠ 0 ⇒ classic-L miss (not a classic recalculation point).
        let doc_governs = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "eip37-governs",
                "source": "testnet:x",
                "kind": "retargeting",
                "settings": {
                    "epoch_length": 1024,
                    "use_last_epochs": 8,
                    "block_interval_ms": 120000,
                    "initial_nbits": 16842752,
                    "eip37_activation_height": 844673,
                    "eip37_epoch_length": 128
                },
                "payload": {
                    "target_height": 844929,
                    "anchor_headers": [
                        { "height": 844801, "nBits": 83934920, "timestamp": 1781063957902i64, "parentId": "0000000000000000000000000000000000000000000000000000000000000000aa" }
                    ]
                },
                "expected": { "nbits": 84150434 }
            }]
        });
        let fpath = vdir.join("Retargeting.eip37.json");
        fs::write(&fpath, serde_json::to_string(&doc_governs).unwrap()).expect("write temp vector");
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(bad, 0, "eip37 arm governs: (T-1)%eip37_epoch_length==0 must PASS chain_path_guard");

        // Case 2: below activation — eip37 arm does NOT govern; classic epoch_length applies.
        // T = 844929 same target but now T < eip37_activation_height: change activation to 900000.
        // (844929-1) % 1024 = 128 != 0 => NOT a classic recalc point => must fire WRONG.
        let tmp2 = std::env::temp_dir().join(format!("santa-chain-eip37b-{}", std::process::id()));
        let vdir2 = tmp2.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir2).expect("create temp dir");
        let doc_below = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "eip37-below-activation",
                "source": "testnet:x",
                "kind": "retargeting",
                "settings": {
                    "epoch_length": 1024,
                    "use_last_epochs": 8,
                    "block_interval_ms": 120000,
                    "initial_nbits": 16842752,
                    "eip37_activation_height": 900000,
                    "eip37_epoch_length": 128
                },
                "payload": {
                    "target_height": 844929,
                    "anchor_headers": [
                        { "height": 843905, "nBits": 83934920, "timestamp": 1781063957902i64, "parentId": "0000000000000000000000000000000000000000000000000000000000000000aa" }
                    ]
                },
                "expected": { "nbits": 84150434 }
            }]
        });
        let fpath2 = vdir2.join("Retargeting.eip37below.json");
        fs::write(&fpath2, serde_json::to_string(&doc_below).unwrap()).expect("write temp vector");
        let bad2 = chain_path_guard(&tmp2, &[fpath2]);
        let _ = fs::remove_dir_all(&tmp2);
        assert!(bad2 > 0, "eip37 below activation: classic epoch_length governs, (T-1)%epoch_length!=0 must fire [WRONG]");

        // Case 3: T == eip37_activation_height exactly (the boundary itself). eip37 arm governs
        // since T >= activation_height; (T-1)%eip37_epoch_length == 0 must PASS.
        // T=844929, act=844929, eip37_l=128, epoch_l=1024: same arithmetic as case 1.
        let tmp3 = std::env::temp_dir().join(format!("santa-chain-eip37c-{}", std::process::id()));
        let vdir3 = tmp3.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir3).expect("create temp dir");
        let doc_exact = json!({
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "eip37-exact-boundary",
                "source": "testnet:x",
                "kind": "retargeting",
                "settings": {
                    "epoch_length": 1024,
                    "use_last_epochs": 8,
                    "block_interval_ms": 120000,
                    "initial_nbits": 16842752,
                    "eip37_activation_height": 844929,
                    "eip37_epoch_length": 128
                },
                "payload": {
                    "target_height": 844929,
                    "anchor_headers": [
                        { "height": 844801, "nBits": 83934920, "timestamp": 1781063957902i64, "parentId": "0000000000000000000000000000000000000000000000000000000000000000aa" }
                    ]
                },
                "expected": { "nbits": 84150434 }
            }]
        });
        let fpath3 = vdir3.join("Retargeting.eip37exact.json");
        fs::write(&fpath3, serde_json::to_string(&doc_exact).unwrap()).expect("write temp vector");
        let bad3 = chain_path_guard(&tmp3, &[fpath3]);
        let _ = fs::remove_dir_all(&tmp3);
        assert_eq!(bad3, 0, "T == eip37_activation_height: eip37 arm governs, (T-1)%eip37_epoch_length==0 must PASS");
    }

    /// Guard zero-division hardening: governing L == 0 fires [WRONG], never panics.
    /// (epoch_length = 0 is schema-invalid and won't appear in committed vectors, but the
    /// guard must not panic if handed such input — it must print [WRONG] and return non-zero.)
    #[test]
    fn chain_path_guard_zero_epoch_length_fires_wrong_not_panic() {
        let tmp = std::env::temp_dir().join(format!("santa-chain-zerol-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("chain").join("any").join("captured");
        fs::create_dir_all(&vdir).expect("create temp dir");
        // Construct a JSON bypassing the schema (write raw) with epoch_length = 0.
        // The guard reads settings["epoch_length"].as_i64() — if it returns 0 we'd divide by zero.
        // The vector schema rejects minimum:1, so this can't come from a blessed vector — but the
        // guard must not panic on such input regardless.
        let raw = r#"{
            "schema": "santa-chain/v1",
            "blessed_by": "test",
            "entries": [{
                "name": "zero-epoch",
                "source": "testnet:x",
                "kind": "retargeting",
                "settings": {
                    "epoch_length": 0,
                    "use_last_epochs": 8,
                    "block_interval_ms": 45000,
                    "initial_nbits": 16842752
                },
                "payload": {
                    "target_height": 1,
                    "anchor_headers": [
                        { "height": 1, "nBits": 16842752, "timestamp": 1000000000000, "parentId": "0000000000000000000000000000000000000000000000000000000000000000aa" }
                    ]
                },
                "expected": { "nbits": 16842752 }
            }]
        }"#;
        let fpath = vdir.join("Retargeting.zero.json");
        fs::write(&fpath, raw).expect("write temp vector");
        // This must not panic — it should just return > 0 (fires [WRONG] or skips via None from as_i64()).
        let bad = chain_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        // epoch_length=0: settings["epoch_length"].as_i64() returns Some(0).
        // governing_l will be 0. (t-1) % 0 would panic in Rust. The guard must handle this.
        // The test verifies: no panic (test completes), and bad > 0 (fires [WRONG]).
        assert!(bad > 0, "epoch_length=0 must fire [WRONG] without panicking");
    }

    #[test]
    fn chain_voting_reject_form_expected_passes() {
        let v = chain_vec_validator();
        let doc = serde_json::json!({
            "schema": "santa-chain/v1",
            "blessed_by": "jvm:ergo-core-6.0.2.1-chain-model",
            "entries": [{
                "name": "hostile-122-without-121",
                "source": "santa:hostile_tables:no-121",
                "kind": "voting",
                "settings": {"voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32},
                "payload": {
                    "boundary_height": 2688,
                    "current_parameters": {"table": {"1": 1250000, "122": 2560, "123": 4}},
                    "vote_stream": [{"height": 2560, "votes": "780000"}],
                    "boundary_votes": "000000",
                    "proposed_update": "0000"
                },
                "expected": {"error": "errored"},
                "diagnostic": {"note": "x", "oracle_note": "java.util.NoSuchElementException: key not found: 121"}
            }]
        });
        assert!(v.is_valid(&doc), "voting reject-form expected must validate");
    }

    #[test]
    fn chain_fork_vote_gate_forms() {
        let v = chain_vec_validator();
        let mut doc = serde_json::json!({
            "schema": "santa-chain/v1",
            "blessed_by": "jvm:ergo-core-6.0.2.1-chain-model",
            "entries": [{
                "name": "gate-pass",
                "source": "santa:fork_vote_gate:pass",
                "kind": "fork_vote_gate",
                "settings": {"voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32, "version2_activation_height": 417792},
                "payload": {
                    "height": 6655,
                    "header_votes": "780000",
                    "current_parameters": {"table": {"1": 1250000, "121": 3686, "122": 2560, "123": 4}}
                },
                "expected": {"valid": true}
            }]
        });
        assert!(v.is_valid(&doc), "gate accept form (valid bool) must validate");
        doc["entries"][0]["expected"] = serde_json::json!({"valid": false});
        assert!(v.is_valid(&doc), "valid:false is a first-class clean verdict");
        doc["entries"][0]["expected"] = serde_json::json!({"error": "errored"});
        assert!(v.is_valid(&doc), "the reject form applies to the gate kind too");
        // settings must carry all four fields for this kind (uniformity, enr ask):
        doc["entries"][0]["expected"] = serde_json::json!({"valid": true});
        doc["entries"][0]["settings"] = serde_json::json!({"voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32});
        assert!(!v.is_valid(&doc), "version2_activation_height is REQUIRED on gate entries");
        // boundary-free heights are legal (mid-epoch is the point) — but 0 is not:
        doc["entries"][0]["settings"] = serde_json::json!({"voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32, "version2_activation_height": 417792});
        doc["entries"][0]["payload"]["height"] = serde_json::json!(0);
        assert!(!v.is_valid(&doc), "height >= 1");
    }

    #[test]
    fn chain_voting_reject_form_with_value_keys_fails() {
        let v = chain_vec_validator();
        let mut doc = serde_json::json!({
            "schema": "santa-chain/v1",
            "blessed_by": "jvm:ergo-core-6.0.2.1-chain-model",
            "entries": [{
                "name": "bad",
                "source": "santa:hostile_tables:bad",
                "kind": "voting",
                "settings": {"voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32},
                "payload": {
                    "boundary_height": 2688,
                    "current_parameters": {"table": {"1": 1}},
                    "vote_stream": [],
                    "boundary_votes": "000000",
                    "proposed_update": "0000"
                },
                "expected": {"error": "errored", "activated_update": "0000"}
            }]
        });
        assert!(!v.is_valid(&doc), "error + value keys together must fail the oneOf");
        // and a retargeting reject form must fail (accept-only kind):
        doc["entries"][0]["kind"] = serde_json::json!("retargeting");
        doc["entries"][0]["settings"] = serde_json::json!({
            "epoch_length": 128, "use_last_epochs": 8, "block_interval_ms": 120000, "initial_nbits": 16842752});
        doc["entries"][0]["payload"] = serde_json::json!({
            "target_height": 129, "anchor_headers": [{}]});
        doc["entries"][0]["expected"] = serde_json::json!({"error": "errored"});
        assert!(!v.is_valid(&doc), "retargeting must stay accept-only");
    }

    #[test]
    fn chain_voting_reject_form_only_errored_token() {
        let v = chain_vec_validator();
        let mut doc = serde_json::json!({
            "schema": "santa-chain/v1",
            "blessed_by": "jvm:ergo-core-6.0.2.1-chain-model",
            "entries": [{
                "name": "bad-token",
                "source": "santa:hostile_tables:bad-token",
                "kind": "voting",
                "settings": {"voting_length": 128, "soft_fork_epochs": 32, "activation_epochs": 32},
                "payload": {
                    "boundary_height": 2688,
                    "current_parameters": {"table": {"1": 1}},
                    "vote_stream": [],
                    "boundary_votes": "000000",
                    "proposed_update": "0000"
                },
                "expected": {"error": "panicked"}
            }]
        });
        assert!(!v.is_valid(&doc), "panicked is never a blessable expected (const errored)");
        doc["entries"][0]["expected"] = serde_json::json!({});
        assert!(!v.is_valid(&doc), "empty expected matches neither oneOf branch");
    }

    // ── AuthDS tier tests ────────────────────────────────────────────────────────

    fn authds_vec_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-authds.vector.schema.json"));
        jsonschema::validator_for(&schema).expect("authds vector schema invalid")
    }

    fn authds_act_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-authds.actuals.schema.json"));
        jsonschema::validator_for(&schema).expect("authds actuals schema invalid")
    }

    /// Minimal well-formed avl_prove vector, correctly filed under authds/any/vendored/.
    fn minimal_authds_prove_vector() -> Value {
        json!({
            "schema": "santa-authds/v1",
            "op": "avl_prove",
            "blessed_by": "test",
            "entries": [{
                "name": "prove-test-001",
                "source": "ergots:packages/avltree/test/fixtures/prover/insert-basic",
                "kind": "avl_prove",
                "settings": { "key_length": 32, "value_length": null },
                "payload": {
                    "operations": [ { "tag": "Insert", "key_hex": "aa", "value_hex": "bb" } ],
                    "gen_proof_after": [0]
                },
                "expected": { "proofs": ["aabb"], "digests": ["ccdd"] }
            }]
        })
    }

    /// A well-formed avl_prove vector validates against the authds schema AND authds_path_guard
    /// returns 0 when filed under authds/any/vendored/.
    #[test]
    fn authds_path_guard_well_formed_passes() {
        let v = authds_vec_validator();
        let doc = minimal_authds_prove_vector();
        assert!(v.is_valid(&doc), "well-formed authds prove vector should pass schema");

        let tmp = std::env::temp_dir().join(format!("santa-authds-test-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let fpath = vdir.join("AvlProve.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert_eq!(bad, 0, "well-formed prove vector under authds/any/vendored/ must have 0 path-guard failures");
    }

    /// Finding 2 regression: gen_proof_after / proofs / digests must be parallel arrays. A
    /// 2-index gen_proof_after with 3 proofs and 1 digest must fire [WRONG].
    #[test]
    fn authds_path_guard_prove_length_mismatch_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-authds-lenmismatch-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let mut doc = minimal_authds_prove_vector();
        doc["entries"][0]["payload"]["gen_proof_after"] = json!([0, 1]);
        doc["entries"][0]["expected"]["proofs"] = json!(["aabb", "ccdd", "eeff"]);
        doc["entries"][0]["expected"]["digests"] = json!(["1122"]);
        let fpath = vdir.join("AvlProve.lenmismatch.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "gen_proof_after=2, proofs=3, digests=1 must fire [WRONG] (parallel-array invariant)");
    }

    /// Minimal well-formed avl_verify vector. `proof_accepted` selects which of the two
    /// legitimate shapes to build: accepted (one results entry per operation, 1 operation here)
    /// or rejected (results == [], the blesser's documented convention for a rejected proof).
    fn minimal_authds_verify_vector(proof_accepted: bool) -> Value {
        let (results, new_digest_hex) = if proof_accepted {
            (json!([{ "ok": true, "value": "cc" }]), json!("dd"))
        } else {
            (json!([]), json!(null))
        };
        json!({
            "schema": "santa-authds/v1",
            "op": "avl_verify",
            "blessed_by": "test",
            "entries": [{
                "name": "verify-test-001",
                "source": "ergots:packages/avltree/test/fixtures/avltree/lookup-basic",
                "kind": "avl_verify",
                "settings": { "key_length": 32, "value_length": 8, "max_num_operations": null, "max_deletes": null },
                "payload": {
                    "starting_digest_hex": "aa",
                    "proof_hex": "bb",
                    "operations": [ { "tag": "Lookup", "key_hex": "aa" } ]
                },
                "expected": {
                    "proof_accepted": proof_accepted,
                    "results": results,
                    "new_digest_hex": new_digest_hex
                }
            }]
        })
    }

    /// Both legitimate avl_verify shapes (accepted-with-matching-results,
    /// rejected-with-empty-results) validate against the schema AND pass authds_path_guard with
    /// 0 failures — proves Finding 4's arity check does not false-positive on either branch.
    #[test]
    fn authds_path_guard_verify_well_formed_passes() {
        let v = authds_vec_validator();

        let doc_accepted = minimal_authds_verify_vector(true);
        assert!(v.is_valid(&doc_accepted), "well-formed accepted-proof verify vector should pass schema");
        let tmp1 = std::env::temp_dir().join(format!("santa-authds-verifyok-accepted-{}", std::process::id()));
        let vdir1 = tmp1.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir1).expect("create temp dir");
        let fpath1 = vdir1.join("AvlVerify.accepted.json");
        fs::write(&fpath1, serde_json::to_string(&doc_accepted).unwrap()).expect("write temp vector");
        let bad1 = authds_path_guard(&tmp1, &[fpath1]);
        let _ = fs::remove_dir_all(&tmp1);
        assert_eq!(bad1, 0, "accepted-proof verify vector with results.length == operations.length must pass path_guard");

        let doc_rejected = minimal_authds_verify_vector(false);
        assert!(v.is_valid(&doc_rejected), "well-formed rejected-proof verify vector should pass schema");
        let tmp2 = std::env::temp_dir().join(format!("santa-authds-verifyok-rejected-{}", std::process::id()));
        let vdir2 = tmp2.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir2).expect("create temp dir");
        let fpath2 = vdir2.join("AvlVerify.rejected.json");
        fs::write(&fpath2, serde_json::to_string(&doc_rejected).unwrap()).expect("write temp vector");
        let bad2 = authds_path_guard(&tmp2, &[fpath2]);
        let _ = fs::remove_dir_all(&tmp2);
        assert_eq!(bad2, 0, "rejected-proof verify vector with results == [] must pass path_guard");
    }

    /// Finding 4, accepted-proof branch: proof_accepted:true requires results.length ==
    /// operations.length exactly. 2 operations with only 1 results entry must fire [WRONG].
    #[test]
    fn authds_path_guard_verify_length_mismatch_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-authds-verifylen-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let mut doc = minimal_authds_verify_vector(true);
        doc["entries"][0]["payload"]["operations"] = json!([
            { "tag": "Lookup", "key_hex": "aa" },
            { "tag": "Lookup", "key_hex": "bb" }
        ]);
        // expected.results stays at length 1 (from the accepted-shape fixture) — short by one op.
        let fpath = vdir.join("AvlVerify.lenmismatch.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "proof_accepted=true with results shorter than operations must fire [WRONG]");
    }

    /// Finding 4, rejected-proof branch: proof_accepted:false requires results == []. A
    /// non-empty results on a rejected proof must fire [WRONG] — this is the branch a check that
    /// only ever exercised accepted proofs would miss entirely.
    #[test]
    fn authds_path_guard_verify_rejected_nonempty_results_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-authds-verifyreject-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let mut doc = minimal_authds_verify_vector(false);
        doc["entries"][0]["expected"]["results"] = json!([{ "ok": false, "value": null }]);
        let fpath = vdir.join("AvlVerify.rejectednonempty.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "proof_accepted=false with non-empty results must fire [WRONG]");
    }

    /// authds vectors must be filed under version "any" — any other label fires [WRONG].
    #[test]
    fn authds_path_guard_bad_version_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-authds-badver-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("v1").join("vendored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = minimal_authds_prove_vector();
        let fpath = vdir.join("AvlProve.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "version other than 'any' must fire [WRONG]");
    }

    /// authds vectors must be filed under provenance "vendored" — any other label fires [WRONG].
    #[test]
    fn authds_path_guard_bad_provenance_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-authds-badprov-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("any").join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let doc = minimal_authds_prove_vector();
        let fpath = vdir.join("AvlProve.test.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "provenance other than 'vendored' must fire [WRONG]");
    }

    /// Per-entry source must start with the ergots avltree fixture prefix.
    #[test]
    fn authds_path_guard_bad_source_prefix_fires_wrong() {
        let tmp = std::env::temp_dir().join(format!("santa-authds-badsrc-{}", std::process::id()));
        let vdir = tmp.join("vectors").join("authds").join("any").join("vendored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let mut doc = minimal_authds_prove_vector();
        doc["entries"][0]["source"] = json!("santa:hand-authored");
        let fpath = vdir.join("AvlProve.badsrc.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = authds_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        assert!(bad > 0, "entry source not starting with the ergots avltree fixture prefix must fire [WRONG]");
    }

    /// authds_actuals_guards returns 0 failures against the real schema.
    #[test]
    fn authds_actuals_guards_all_pass() {
        let v = authds_act_validator();
        let bad = authds_actuals_guards(&v);
        assert_eq!(bad, 0, "authds_actuals_guards should report 0 failures");
    }

    /// Actuals: empty file (zero entries) must be rejected (contract: minProperties 1).
    #[test]
    fn authds_actuals_empty_file_rejected() {
        let v = authds_act_validator();
        let doc = json!({});
        assert!(!v.is_valid(&doc), "empty actuals file must be rejected (minProperties 1)");
    }

    /// Actuals: panicked without note must be rejected.
    #[test]
    fn authds_actuals_panicked_without_note_rejected() {
        let v = authds_act_validator();
        let doc = json!({"p#0": {"error": "panicked"}});
        assert!(!v.is_valid(&doc), "panicked without note must be rejected by authds actuals schema");
    }

    /// Actuals: a non-null error must not carry verdict field values (proofs/digests here).
    #[test]
    fn authds_actuals_errored_with_verdict_fields_rejected() {
        let v = authds_act_validator();
        let doc = json!({"p#0": {"error": "errored", "proofs": ["aa"], "digests": ["bb"]}});
        assert!(!v.is_valid(&doc), "errored row carrying non-null proofs/digests must be rejected");
    }

    /// Actuals: error null with zero verdict fields present (no shape satisfied) must be rejected.
    #[test]
    fn authds_actuals_null_error_missing_verdict_rejected() {
        let v = authds_act_validator();
        let doc = json!({"p#0": {"error": null}});
        assert!(!v.is_valid(&doc), "error:null with no verdict fields must be rejected (no verdict produced)");
    }

    /// Actuals: error null carrying only proof-shaped fields (verify's new_digest_hex key entirely
    /// absent) must be rejected — the missing-key vs. present-as-null distinction is load-bearing.
    #[test]
    fn authds_actuals_verify_missing_new_digest_hex_key_rejected() {
        let v = authds_act_validator();
        let doc = json!({"v#0": {"error": null, "proof_accepted": true, "results": []}});
        assert!(!v.is_valid(&doc), "avl_verify verdict missing the new_digest_hex key entirely must be rejected");
    }

    /// Actuals: new_digest_hex present as null (poisoned verifier / rejected proof) is a legitimate
    /// value, not an absent field — must be accepted alongside a full verdict.
    #[test]
    fn authds_actuals_verify_null_digest_is_legitimate_value() {
        let v = authds_act_validator();
        let doc = json!({"v#0": {"error": null, "proof_accepted": false, "results": [], "new_digest_hex": null}});
        assert!(v.is_valid(&doc), "new_digest_hex: null with proof_accepted/results present is a legitimate avl_verify verdict");
    }

    // ---- block: empty proofBytes is legal ONLY in the proofless class -------------------
    //
    // The invariant used to live in the schema (`proofBytes` pattern `^[0-9a-f]+$`) until the
    // proofless mutation class needed an empty string to be representable at all. It was then
    // relaxed corpus-wide to `*` and re-imposed in `block_path_guard` as a SUBSTRING test on the
    // free-text `source` field — so any entry whose source merely contained "proofless" escaped
    // the check. These tests pin the invariant back in the schema, keyed on the controlled `op`
    // discriminator, so the substring hole cannot reopen.

    fn block_vec_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-block.vector.schema.json"));
        jsonschema::validator_for(&schema).expect("block vector schema invalid")
    }

    fn minimal_block_vector(op: &str, source: &str, proof_bytes: &str) -> Value {
        json!({
            "schema": "santa-block/v1",
            "op": op,
            "blessed_by": "test",
            "entries": [{
                "name": "test-entry",
                "source": source,
                "parent_digest": "ab".repeat(33),
                "headers": [],
                "parameters": { "table": {} },
                "block": {
                    "header": {},
                    // the section's bytes: a 32-byte header id and a zero transaction count
                    "blockTransactions": format!("{}00", "cd".repeat(32)),
                    "extension": {},
                    "adProofs": { "proofBytes": proof_bytes }
                },
                "boxes": [],
                "version": { "activated": 3, "ergoTree": 3 },
                "expected": {
                    "valid": false, "post_digest": null, "cost": null, "reason": "MissingProof"
                }
            }]
        })
    }

    /// Baseline: a normal block vector with real proof bytes passes.
    #[test]
    fn block_vector_nonempty_proofbytes_passes() {
        let v = block_vec_validator();
        let doc = minimal_block_vector(
            "block:mutation:stateroot-flip", "santa:mutation:stateroot-flip:over:2666", "0102ab");
        assert!(v.is_valid(&doc), "non-empty proofBytes must pass the block schema");
    }

    /// The transactions travel as the section's BYTES. The node-API JSON form they had until
    /// 2026-11-11 must fail: a JSON transaction re-writes its trees, so a runner rebuilding the
    /// section through a writer lost an as-received encoding (donner on kept-tree-bytes-in-block).
    #[test]
    fn block_vector_json_transactions_fail_the_schema() {
        let v = block_vec_validator();
        let mut doc = minimal_block_vector(
            "block:mutation:stateroot-flip", "santa:mutation:stateroot-flip:over:2666", "0102ab");
        doc["entries"][0]["block"]["blockTransactions"] =
            json!({ "headerId": "cd".repeat(32), "blockVersion": 4, "transactions": [] });
        assert!(!v.is_valid(&doc), "a node-API JSON transactions section must fail the block schema");
        doc["entries"][0]["block"]["blockTransactions"] = json!("cd".repeat(32));
        assert!(!v.is_valid(&doc), "a section without even a transaction count must fail");
        doc["entries"][0]["block"]["blockTransactions"] = json!(format!("{}0", "cd".repeat(32)));
        assert!(!v.is_valid(&doc), "an odd-length hex section must fail");
    }

    /// Empty proofBytes on a NON-proofless op must be rejected by the schema itself.
    #[test]
    fn block_vector_empty_proofbytes_fails_on_non_proofless_op() {
        let v = block_vec_validator();
        let doc = minimal_block_vector(
            "block:mutation:stateroot-flip", "santa:mutation:stateroot-flip:over:2666", "");
        assert!(!v.is_valid(&doc),
            "empty proofBytes outside the proofless class must fail the block schema");
    }

    /// Empty proofBytes IS legal under the proofless op — the class must stay representable.
    #[test]
    fn block_vector_empty_proofbytes_passes_on_proofless_op() {
        let v = block_vec_validator();
        let doc = minimal_block_vector(
            "block:mutation:proofless", "santa:mutation:proofless:over:bigint-downcast-2666", "");
        assert!(v.is_valid(&doc),
            "the proofless class must be able to carry empty proofBytes");
    }

    /// THE HOLE THE SUBSTRING GUARD LEFT OPEN: a source containing "proofless" on a non-proofless
    /// op no longer buys an exemption — the schema keys on `op`, not on free text.
    #[test]
    fn block_vector_proofless_in_source_does_not_exempt_a_non_proofless_op() {
        let v = block_vec_validator();
        let doc = minimal_block_vector(
            "block:mutation:stateroot-flip", "santa:mutation:near-proofless:over:2666", "");
        assert!(!v.is_valid(&doc),
            "a 'proofless' substring in source must NOT exempt a non-proofless op");
    }

    /// The committed proofless vector validates against the real schema.
    #[test]
    fn committed_proofless_vector_passes_schema() {
        let v = block_vec_validator();
        let path = Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../..").join("vectors/block/v6/authored/proofless.json");
        let doc = load(&path);
        assert!(v.is_valid(&doc), "committed proofless.json must satisfy the block schema");
    }

    /// Writes `doc` into a temp vectors/block/v6/authored/ tree, runs block_path_guard, cleans up.
    fn block_guard_on(doc: Value, tag: &str) -> u32 {
        let tmp = std::env::temp_dir()
            .join(format!("santa-block-test-{}-{tag}", std::process::id()));
        let vdir = tmp.join("vectors").join("block").join("v6").join("authored");
        fs::create_dir_all(&vdir).expect("create temp dir");
        let fpath = vdir.join("probe.json");
        fs::write(&fpath, serde_json::to_string(&doc).unwrap()).expect("write temp vector");
        let bad = block_path_guard(&tmp, &[fpath]);
        let _ = fs::remove_dir_all(&tmp);
        bad
    }

    /// The guard (the belt-and-braces layer under the schema) exempts the proofless class...
    #[test]
    fn block_guard_allows_empty_proofbytes_under_proofless_op() {
        let doc = minimal_block_vector(
            "block:mutation:proofless", "santa:mutation:proofless:over:bigint-downcast-2666", "");
        assert_eq!(block_guard_on(doc, "ok"), 0,
            "proofless op must not trip the proofBytes guard");
    }

    /// ...and no longer accepts a free-text "proofless" in `source` as an exemption.
    #[test]
    fn block_guard_rejects_empty_proofbytes_when_only_source_says_proofless() {
        let doc = minimal_block_vector(
            "block:mutation:stateroot-flip", "santa:mutation:near-proofless:over:2666", "");
        assert!(block_guard_on(doc, "hole") > 0,
            "a 'proofless' substring in source must not exempt a non-proofless op");
    }

    // ---- eval: the Value binding kind ---------------------------------------------------
    //
    // A register or context-variable value may travel as the bytes a node itself reads
    // (`{"kind":"Value","bytes_hex":…}`, runner contract §4). It is a BINDING form: accepted at a
    // binding position, refused nested inside an SValue and as an expected value.

    fn eval_vec_validator() -> Validator {
        let schema = load(&schema_dir().join("santa-eval.vector.schema.json"));
        jsonschema::validator_for(&schema).expect("eval vector schema invalid")
    }

    fn eval_entry(binding_field: (&str, Value)) -> Value {
        let mut e = json!({
            "name": "e#0", "tree_bytes_hex": "0b0e",
            "version": { "activated": 3, "ergoTree": 3 },
            "expected": { "value": { "kind": "Int", "value": 1 }, "cost": 10, "error": null }
        });
        e[binding_field.0] = binding_field.1;
        e
    }

    fn eval_vector(schema: &str, entry: Value) -> Value {
        json!({ "schema": schema, "op": "test-op", "blessed_by": "test", "source": "test", "entries": [entry] })
    }

    #[test]
    fn eval_value_binding_is_accepted_only_at_a_binding_position() {
        let v = eval_vec_validator();
        let value = json!({ "kind": "Value", "bytes_hex": "0e020102" });
        let int7 = json!({ "kind": "Int", "value": 7 });
        let v2 = |input: Value| eval_vector("santa-eval/v2", eval_entry(("input", input)));
        let v3 = |b: Value| eval_vector("santa-eval/v3",
            eval_entry(("inputs", json!([{ "extension": { "11": b } }]))));

        assert!(v.is_valid(&v2(int7.clone())), "the SValue baseline must pass");
        assert!(v.is_valid(&v2(value.clone())), "a Value binding must pass as a v2 input");
        assert!(v.is_valid(&v3(int7.clone())), "the v3 SValue baseline must pass");
        assert!(v.is_valid(&v3(value.clone())), "a Value binding must pass in a v3 input extension");

        let nested = json!({ "kind": "Coll", "elem": { "tag": "SInt" }, "items": [value.clone()] });
        assert!(!v.is_valid(&v2(nested)), "a Value must not nest inside a Coll");
        let mut doc = v2(int7.clone());
        doc["entries"][0]["expected"]["value"] = value.clone();
        assert!(!v.is_valid(&doc), "a Value is never an expected value");
        assert!(!v.is_valid(&v2(json!({ "kind": "Value", "bytes_hex": "" }))), "empty bytes must fail");
        assert!(!v.is_valid(&v2(json!({ "kind": "Value", "bytes_hex": "0E" }))), "upper-case hex must fail");
        assert!(!v.is_valid(&v2(json!({ "kind": "Value", "bytes_hex": "0e", "tpe": "SInt" }))),
            "a Value carries its bytes only: the type is in them");
    }

    /// `vectors/grading.json` parses, and every tier has a default label naming a grading type.
    #[test]
    fn the_committed_grading_file_parses_and_covers_every_tier() {
        let doc = load(&Path::new(env!("CARGO_MANIFEST_DIR")).join("../../vectors/grading.json"));
        let g = santa_check::grading::Grading::parse(&doc).unwrap_or_else(|e| panic!("{e}"));
        for t in ["eval", "wire", "transaction", "block", "chain", "authds", "nipopow"] {
            g.label_for(t, &json!({})).unwrap_or_else(|e| panic!("{t}: {e}"));
        }
    }

    /// The grading file's schema accepts the committed file.
    #[test]
    fn the_grading_schema_accepts_the_committed_file() {
        let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
        let v = jsonschema::validator_for(&load(&root.join("schema/santa-grading.schema.json"))).expect("valid schema");
        let doc = load(&root.join("vectors/grading.json"));
        let errs: Vec<String> = v.iter_errors(&doc).map(|e| e.to_string()).collect();
        assert!(errs.is_empty(), "{errs:?}");
    }

    /// Every tier's vector schema admits an optional string `grading` (the file's grading label): a real file of the
    /// tier validates with one added, and not with a non-string one.
    #[test]
    fn every_vector_schema_admits_a_grading_label() {
        let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
        for t in ["eval", "wire", "transaction", "block", "chain", "authds", "nipopow"] {
            let v = jsonschema::validator_for(&load(&root.join(format!("schema/santa-{t}.vector.schema.json")))).unwrap();
            let file = json_files(&root.join("vectors").join(t)).into_iter().next().expect("a vector of the tier");
            let mut doc = load(&file);
            assert!(v.is_valid(&doc), "{t}: {} as committed", file.display());
            doc["grading"] = json!(t);
            assert!(v.is_valid(&doc), "{t}: with a grading label");
            doc["grading"] = json!(5);
            assert!(!v.is_valid(&doc), "{t}: a grading label is a string");
        }
    }

    /// A vector file naming a grading label that `vectors/grading.json` does not define is counted.
    #[test]
    fn an_unknown_grading_label_is_counted() {
        let grading = santa_check::grading::Grading::parse(&load(
            &Path::new(env!("CARGO_MANIFEST_DIR")).join("../../vectors/grading.json"),
        ))
        .unwrap();
        let docs = vec![
            (PathBuf::from("a.json"), json!({ "grading": "nope" })),
            (PathBuf::from("b.json"), json!({ "grading": "eval" })),
            (PathBuf::from("c.json"), json!({})),
        ];
        assert_eq!(grading_label_guard(&docs, &grading), 1);
    }

    /// A `tiers` key that is not one of SANTA's seven tiers (a typo like `evaI`) is listed.
    #[test]
    fn an_unknown_tier_key_in_the_grading_file_is_listed() {
        let mut doc = load(&Path::new(env!("CARGO_MANIFEST_DIR")).join("../../vectors/grading.json"));
        doc["tiers"]["evaI"] = json!("eval");
        let g = santa_check::grading::Grading::parse(&doc).unwrap();
        assert_eq!(unknown_tier_keys(&g), vec!["evaI".to_string()]);
    }
}

