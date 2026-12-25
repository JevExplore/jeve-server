"""schema.json(build.sh가 마이그레이션 DB에서 뽑은 구조)을 dbdiagram.io 에디터용 DBML로 바꿈.

사용: python3 to_dbml.py schema.json ../../docs/erd.dbml
- 칸·타입·NULL·기본값·PK·UNIQUE·FK는 DB 그대로, 설명(Note)은 DB COMMENT 그대로 (COMMENT 원본은 docs/erd-dbdiagram.sql)
- 테이블은 아래 GROUPS(논리 묶음) 순서로 쓰고 묶음마다 색을 줌. 새 테이블이 생기면 GROUPS에 넣어야 함 (빠지면 멈춤)
"""
import json
import re
import sys

# docs/erd.md "논리 묶음"과 같게. (id, 설명, 색, 테이블)
GROUPS = [
    ("login", "① 로그인: 다른 묶음과 FK 없음", "#2E86DE",
     ["auth.app_user", "search.query_history"]),
    ("raw_source", "② 원천 (정규화 전)", "#7F8C8D",
     ["identity.person", "source.document", "source.row"]),
    ("reference", "③ 기준 데이터 (마스터, 별칭 사전)", "#27AE60",
     ["master.domain", "master.client", "master.program", "master.project", "master.tech", "master.role",
      "master.change_log", "dictionary.catalog", "dictionary.rule", "dictionary.rule_version"]),
    ("normalize_work", "④ 정규화 작업 (판정, 검토, 재판정)", "#E67E22",
     ["work.career", "work.norm_item", "work.decision_log", "work.review_task", "work.review_task_item",
      "ops.refresh_job", "ops.refresh_target"]),
    ("final_result", "⑤ 확정 (정규화 후)", "#8E44AD",
     ["final.approval", "final.participation", "final.participation_segment", "final.person_tech",
      "final.person_profile", "final.segment_role", "final.segment_tech"]),
    ("export", "⑥ 내보내기 (Neo4j 반영 대기열)", "#C0392B",
     ["ops.outbox"]),
]

HEADER = [
    "// JevE RDS ERD. dbdiagram.io 에디터에 그대로 붙여 넣는 DBML. 이 파일은 scripts/erd/build.sh가 만듦 (손으로 고치지 않음)",
    "// 원본은 src/main/resources/db/migration. CHECK 제약은 Note로 옮김. 뷰 2개(final.participation_role, participation_tech)와 인덱스는 없음. talent_v2 제외",
    "// 색: 로그인 파랑, 원천 회색, 기준 초록, 정규화 작업 주황, 확정 보라, 내보내기 빨강",
    "",
]


def quote(text):
    return "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'"


def ident(name):
    return name if re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", name) else '"%s"' % name


def column_type(pg_type):
    t = pg_type.replace("timestamp with time zone", "timestamptz").replace("character varying", "varchar")
    return t if re.fullmatch(r"[a-z]+(\(\d+(,\d+)?\))?", t) else '"%s"' % t


def default(expr):
    if expr is None:
        return None
    literal = re.fullmatch(r"'(.*)'::[\w \[\]\"]+", expr)
    if literal:
        return quote(literal[1])
    if re.fullmatch(r"-?\d+(\.\d+)?", expr) or expr in ("true", "false"):
        return expr
    return "`%s`" % expr


def table_block(table, color):
    keys = table["keys"] or []
    single_pk = [k["cols"][0] for k in keys if k["type"] == "p" and len(k["cols"]) == 1]
    single_unique = [k["cols"][0] for k in keys if k["type"] == "u" and len(k["cols"]) == 1]
    lines = ["Table %s.%s [headercolor: %s] {" % (table["schema"], ident(table["name"]), color)]
    for col in table["cols"]:
        settings = []
        if col["name"] in single_pk:
            settings.append("pk")
        elif col["notnull"]:
            settings.append("not null")
        if col["name"] in single_unique:
            settings.append("unique")
        value = default(col["def"])
        if value:
            settings.append("default: " + value)
        if col["note"]:
            settings.append("note: " + quote(col["note"]))
        suffix = " [" + ", ".join(settings) + "]" if settings else ""
        lines.append("  %s %s%s" % (ident(col["name"]), column_type(col["type"]), suffix))
    multi = [k for k in keys if len(k["cols"]) > 1]
    if multi:
        lines.append("  indexes {")
        for k in multi:
            lines.append("    (%s) [%s]" % (", ".join(map(ident, k["cols"])), "pk" if k["type"] == "p" else "unique"))
        lines.append("  }")
    if table["note"]:
        lines.append("  Note: " + quote(table["note"]))
    lines.append("}")
    return lines


def ref_end(full_name, cols):
    schema, name = full_name.split(".")
    return "%s.%s.%s" % (schema, ident(name), cols[0] if len(cols) == 1 else "(" + ", ".join(cols) + ")")


def main(schema_path, out_path):
    data = json.load(open(schema_path, encoding="utf-8"))
    tables = {"%s.%s" % (t["schema"], t["name"]): t for t in data["tables"]}
    listed = [name for _, _, _, names in GROUPS for name in names]
    missing, extra = set(tables) - set(listed), set(listed) - set(tables)
    if missing or extra or len(listed) != len(set(listed)):
        sys.exit("GROUPS와 DB 테이블이 다름. 빠진 것 %s, 없는 것 %s" % (sorted(missing), sorted(extra)))

    out = list(HEADER)
    for _, _, color, names in GROUPS:
        for name in names:
            out += table_block(tables[name], color) + [""]
    out.append("// 관계")
    for fk in sorted(data["fks"], key=lambda f: (f["from"], f["fcols"])):
        out.append("Ref: %s > %s" % (ref_end(fk["from"], fk["fcols"]), ref_end(fk["to"], fk["tcols"])))
    out += ["", "// 논리 묶음 (docs/erd.md \"논리 묶음\")"]
    for gid, label, color, names in GROUPS:
        out += ["// " + label, "TableGroup %s [color: %s] {" % (gid, color)] + ["  " + n for n in names] + ["}"]
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(out) + "\n")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
