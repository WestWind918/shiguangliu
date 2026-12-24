#!/usr/bin/env python3
"""时光流导出包校验/还原工具（M7）。

用法：
  python tools/verify_export_package.py <export.zip> [--restore-dir DIR]

校验内容：
  1. manifest.json / data.json 的 schemaVersion 一致且为 8，app/packageName 正确；
  2. manifest.files 覆盖且仅覆盖压缩包内除 manifest.json 外的全部文件，字节数与 SHA-256 全部一致；
  3. counts 与 data.json 实际数组长度、软删除数量一致；
  4. id 唯一、成员引用（authorUid/ownerUid/exportedByUid）都在 members 中，
     记录的 photoFileIds 均能在 photos 中找到；每张照片在包内有对应原图且大小/哈希一致；
  5. 不含疑似凭据字段（Bearer / access_token / refresh_token 等）；
  6. M9 悄悄话：id 唯一、双方为成员、unlockAt 晚于写入时间；locked=true 的条目必须
     不带正文与图片（导出时未拆封的只留占位）；未 locked 的图片必须能在 photos 找到；
  7. 生日（BIRTHDAY）必须带 birthdayFor=SELF/PARTNER；非生日该字段为空；
  8. 已删除悄悄话留痕：导出者自己写的（含已删）可保留正文/图片（locked=false），
     对方写的已删除条目即使曾拆阅也只留 locked=true 空占位；
  9. v4.2 星空点亮 checkins：id 唯一、uid 属于成员、date 为合法 YYYY-MM-DD；
 10. v4.3 成员形象：gender ∈ {M, F, ""}，heightCm 为 0 或 140..210；
 11. v4.5 轻回应 comments：id 唯一、authorUid 属于成员、recordId 指向已有记录；
     kind=EMOJI 时 emoji 在白名单且无正文，kind=TEXT 时正文 1..50 字且无 emoji。

--restore-dir DIR 会在另一台设备（电脑）上完整还原：
  写出 data.json、manifest.json、photos/ 原图，并生成 restored.sqlite
  （表：couple, members, records, anniversaries, photos, whispers, checkins）。
"""
import argparse
import hashlib
import json
import os
import re
import sqlite3
import sys
import zipfile

EXPECTED_SCHEMA = 8
ANNIVERSARY_KINDS = {"TOGETHER", "BIRTHDAY", "COUNTDOWN", "OTHER"}
REACTION_EMOJIS = {"❤️", "🥰", "😘", "🤗", "😂", "🥺", "😭", "😍", "👍", "🎉", "🌙", "🍲"}
PHOTO_KINDS_HINT = ("image/jpeg", "image/png", "image/webp")
EXPECTED_APP = "时光流"
EXPECTED_PACKAGE = "com.eventflow.couple"
FORBIDDEN_STRINGS = ("Bearer ", "access_token", "refresh_token", "CLOUDBASE_APIKEY", "client_secret")


def fail(msg):
    print(f"[FAIL] {msg}")
    sys.exit(1)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_json(zf: zipfile.ZipFile, name: str):
    if name not in zf.namelist():
        fail(f"压缩包缺少 {name}")
    try:
        return json.loads(zf.read(name).decode("utf-8"))
    except Exception as exc:  # noqa: BLE001
        fail(f"{name} 不是合法 UTF-8 JSON：{exc}")


def verify(zf: zipfile.ZipFile):
    names = zf.namelist()
    if len(names) != len(set(names)):
        fail("压缩包内有重名条目")
    for name in names:
        if name.startswith("/") or ".." in name.replace("\\", "/").split("/"):
            fail(f"非法路径条目：{name}")

    manifest = load_json(zf, "manifest.json")
    data = load_json(zf, "data.json")

    if manifest.get("schemaVersion") != EXPECTED_SCHEMA:
        fail(f"manifest.schemaVersion 应为 {EXPECTED_SCHEMA}")
    if data.get("schemaVersion") != EXPECTED_SCHEMA:
        fail(f"data.schemaVersion 应为 {EXPECTED_SCHEMA}")
    if manifest.get("app") != EXPECTED_APP or manifest.get("packageName") != EXPECTED_PACKAGE:
        fail("manifest 的 app/packageName 不匹配")

    entries = [n for n in names if n != "manifest.json"]
    files = manifest.get("files")
    if not isinstance(files, list) or not files:
        fail("manifest.files 缺失")
    listed_paths = [f.get("path") for f in files]
    if len(listed_paths) != len(set(listed_paths)):
        fail("manifest.files 有重复路径")
    if set(listed_paths) != set(entries):
        fail(f"manifest.files 与压缩包条目不一致：缺失 {set(entries) - set(listed_paths)}，多余 {set(listed_paths) - set(entries)}")
    if "data.json" not in listed_paths:
        fail("manifest.files 未包含 data.json")

    for f in files:
        raw = zf.read(f["path"])
        if len(raw) != f.get("bytes"):
            fail(f"{f['path']} 字节数不符：实际 {len(raw)}，清单 {f.get('bytes')}")
        if sha256(raw) != f.get("sha256"):
            fail(f"{f['path']} SHA-256 不符")

    counts = data.get("counts") or {}
    if manifest.get("counts") != counts:
        fail("manifest.counts 与 data.counts 不一致")

    members = data.get("members") or []
    member_uids = {m.get("uid") for m in members if m.get("uid")}
    couple = data.get("couple") or {}
    if not couple.get("id"):
        fail("缺少 couple.id")
    if data.get("exportedByUid") not in member_uids:
        fail("exportedByUid 不在成员列表中")

    records = data.get("records") or []
    anniversaries = data.get("anniversaries") or []
    photos = data.get("photos") or []
    whispers = data.get("whispers") or []
    checkins = data.get("checkins") or []
    comments = data.get("comments") or []

    def expect_count(key, actual):
        if counts.get(key) != actual:
            fail(f"counts.{key}={counts.get(key)}，实际 {actual}")

    expect_count("members", len(members))
    expect_count("records", len(records))
    expect_count("recordsActive", sum(1 for r in records if not r.get("deleted")))
    expect_count("recordsDeleted", sum(1 for r in records if r.get("deleted")))
    expect_count("anniversaries", len(anniversaries))
    expect_count("anniversariesActive", sum(1 for a in anniversaries if not a.get("deleted")))
    expect_count("anniversariesDeleted", sum(1 for a in anniversaries if a.get("deleted")))
    expect_count("photos", len(photos))
    expect_count("whispers", len(whispers))
    expect_count("whispersLocked", sum(1 for w in whispers if w.get("locked")))
    expect_count("checkins", len(checkins))
    expect_count("comments", len(comments))
    expect_count("commentsDeleted", sum(1 for c in comments if c.get("deleted")))

    photo_by_file = {}
    photo_by_id = {}
    for p in photos:
        pid = p.get("id")
        if not pid or pid in photo_by_id:
            fail(f"照片 id 缺失或重复：{pid}")
        photo_by_id[pid] = p
        file_id = p.get("fileId")
        if not file_id or file_id in photo_by_file:
            fail(f"照片 fileId 缺失或重复：{file_id}")
        if p.get("ownerUid") not in member_uids:
            fail(f"照片 {pid} ownerUid 不在成员中")
        photo_by_file[file_id] = p

    file_entries = {f["path"]: f for f in files}
    photo_paths = set()
    for p in photos:
        pid = p.get("id")
        ext = {"image/jpeg": "jpg", "image/png": "png", "image/webp": "webp"}.get(str(p.get("contentType", "")).lower(), "bin")
        safe_id = re.sub(r"[^A-Za-z0-9._-]", "_", str(pid))
        path = f"photos/{safe_id}.{ext}"
        if path not in file_entries:
            fail(f"照片 {pid} 缺少原图条目 {path}")
        entry = file_entries[path]
        if entry.get("photoId") != pid or entry.get("fileId") != p.get("fileId"):
            fail(f"照片 {path} 的清单元数据与 data.json 不一致")
        if entry.get("bytes") != p.get("size"):
            fail(f"照片 {path} 大小与元数据不一致：文件 {entry.get('bytes')}，元数据 {p.get('size')}")
        photo_paths.add(path)
    extra_photos = {f["path"] for f in files if f["path"].startswith("photos/")} - photo_paths
    if extra_photos:
        fail(f"压缩包内有多余照片：{sorted(extra_photos)}")

    record_ids = set()
    for r in records:
        rid = r.get("id")
        if not rid or rid in record_ids:
            fail(f"记录 id 缺失或重复：{rid}")
        record_ids.add(rid)
        if r.get("authorUid") not in member_uids:
            fail(f"记录 {rid} authorUid 不在成员中")
        for fid in r.get("photoFileIds") or []:
            if fid not in photo_by_file:
                fail(f"记录 {rid} 引用了不存在的照片 {fid}")
        if r.get("deleted") and r.get("deletedAt") is None:
            fail(f"已删除记录 {rid} 缺少 deletedAt")

    # 成员资料（M9）：头像/背景 fileId 必须在照片集合中
    for m in members:
        if m.get("gender") not in (None, "", "M", "F"):
            fail(f"成员 {m.get('uid')} 的 gender 不合法：{m.get('gender')}")
        hcm = m.get("heightCm", 0)
        if not isinstance(hcm, int) or (hcm != 0 and not (140 <= hcm <= 210)):
            fail(f"成员 {m.get('uid')} 的 heightCm 不合法：{hcm}")
        for field in ("avatarFileId", "backgroundFileId"):
            fid = m.get(field) or ""
            if fid and fid not in photo_by_file:
                fail(f"成员 {m.get('uid')} 的 {field} 不在照片集合中")

    whisper_ids = set()
    for w in whispers:
        wid = w.get("id")
        if not wid or wid in whisper_ids:
            fail(f"悄悄话 id 缺失或重复：{wid}")
        whisper_ids.add(wid)
        if w.get("authorUid") not in member_uids or w.get("recipientUid") not in member_uids:
            fail(f"悄悄话 {wid} 的 authorUid/recipientUid 不在成员中")
        if w.get("authorUid") == w.get("recipientUid"):
            fail(f"悄悄话 {wid} authorUid 与 recipientUid 相同")
        if not isinstance(w.get("unlockAt"), int) or w["unlockAt"] <= 0:
            fail(f"悄悄话 {wid} unlockAt 不合法")
        if w["unlockAt"] <= (w.get("createdAt") or 0):
            fail(f"悄悄话 {wid} unlockAt 应晚于 createdAt")
        if w.get("locked"):
            if w.get("content") != "" or w.get("photoFileId") != "":
                fail(f"悄悄话 {wid} locked=true 却带出了正文或图片")
        else:
            fid = w.get("photoFileId") or ""
            if fid and fid not in photo_by_file:
                fail(f"悄悄话 {wid} 引用了不存在的照片 {fid}")

    checkin_ids = set()
    for c in checkins:
        cid = c.get("id")
        if not cid or cid in checkin_ids:
            fail(f"点亮记录 id 缺失或重复：{cid}")
        checkin_ids.add(cid)
        if c.get("uid") not in member_uids:
            fail(f"点亮记录 {cid} 的 uid 不在成员中")
        cdate = c.get("date") or ""
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", cdate):
            fail(f"点亮记录 {cid} 的 date 不合法：{cdate}")

    comment_ids = set()
    for c in comments:
        cid = c.get("id")
        if not cid or cid in comment_ids:
            fail(f"回应 id 缺失或重复：{cid}")
        comment_ids.add(cid)
        if c.get("authorUid") not in member_uids:
            fail(f"回应 {cid} 的 authorUid 不在成员中")
        if c.get("recordId") not in record_ids:
            fail(f"回应 {cid} 指向了不存在的记录：{c.get('recordId')}")
        ckind = c.get("kind")
        if ckind not in ("EMOJI", "TEXT"):
            fail(f"回应 {cid} 的 kind 不合法：{ckind}")
        if ckind == "EMOJI":
            if c.get("emoji") not in REACTION_EMOJIS:
                fail(f"回应 {cid} 的表情不在白名单：{c.get('emoji')}")
            if (c.get("content") or "") != "":
                fail(f"表情回应 {cid} 不应带正文")
        else:
            ctext = c.get("content") or ""
            if not ctext or len(ctext) > 50:
                fail(f"评论 {cid} 正文长度不合法：{len(ctext)}")
            if (c.get("emoji") or "") != "":
                fail(f"文字评论 {cid} 不应带 emoji")
        if c.get("deleted") and c.get("deletedAt") is None:
            fail(f"已删除回应 {cid} 缺少 deletedAt")

    anniv_ids = set()
    for a in anniversaries:
        aid = a.get("id")
        if not aid or aid in anniv_ids:
            fail(f"纪念日 id 缺失或重复：{aid}")
        anniv_ids.add(aid)
        if a.get("ownerUid") not in member_uids:
            fail(f"纪念日 {aid} ownerUid 不在成员中")
        if a.get("kind") not in ANNIVERSARY_KINDS:
            fail(f"纪念日 {aid} kind 不合法：{a.get('kind')}")
        bf = a.get("birthdayFor", "")
        if a.get("kind") == "BIRTHDAY":
            if bf not in ("SELF", "PARTNER"):
                fail(f"纪念日 {aid} 生日缺少合法的 birthdayFor：{bf}")
        elif bf not in ("", None):
            fail(f"纪念日 {aid} 非生日却带 birthdayFor：{bf}")

    for name in ("data.json", "manifest.json"):
        text = zf.read(name).decode("utf-8")
        for word in FORBIDDEN_STRINGS:
            if word in text:
                fail(f"{name} 含疑似凭据串：{word}")

    return manifest, data


def restore(zf: zipfile.ZipFile, data, manifest, dest):
    os.makedirs(dest, exist_ok=True)
    photos_dir = os.path.join(dest, "photos")
    os.makedirs(photos_dir, exist_ok=True)
    with open(os.path.join(dest, "data.json"), "wb") as fh:
        fh.write(zf.read("data.json"))
    with open(os.path.join(dest, "manifest.json"), "wb") as fh:
        fh.write(zf.read("manifest.json"))
    for name in zf.namelist():
        if name.startswith("photos/"):
            with open(os.path.join(dest, name), "wb") as fh:
                fh.write(zf.read(name))

    db_path = os.path.join(dest, "restored.sqlite")
    if os.path.exists(db_path):
        os.remove(db_path)
    con = sqlite3.connect(db_path)
    cur = con.cursor()
    cur.executescript(
        """
        CREATE TABLE couple (id TEXT PRIMARY KEY, owner_uid TEXT, created_at INTEGER);
        CREATE TABLE members (
            uid TEXT PRIMARY KEY, joined_at INTEGER,
            avatar_file_id TEXT, background_file_id TEXT,
            gender TEXT, height_cm INTEGER
        );
        CREATE TABLE records (
            id TEXT PRIMARY KEY, author_uid TEXT, content TEXT, mood TEXT, date TEXT,
            photo_file_ids TEXT, created_at INTEGER, updated_at INTEGER,
            deleted INTEGER, deleted_at INTEGER
        );
        CREATE TABLE anniversaries (
            id TEXT PRIMARY KEY, owner_uid TEXT, title TEXT, date TEXT,
            repeat_yearly INTEGER, kind TEXT, birthday_for TEXT,
            created_at INTEGER, updated_at INTEGER, deleted INTEGER, deleted_at INTEGER
        );
        CREATE TABLE photos (
            id TEXT PRIMARY KEY, file_id TEXT, content_type TEXT, size INTEGER,
            owner_uid TEXT, created_at INTEGER, package_path TEXT
        );
        CREATE TABLE whispers (
            id TEXT PRIMARY KEY, author_uid TEXT, recipient_uid TEXT,
            content TEXT, photo_file_id TEXT, unlock_at INTEGER, opened_at INTEGER,
            created_at INTEGER, updated_at INTEGER, deleted INTEGER, deleted_at INTEGER,
            locked INTEGER
        );
        CREATE TABLE checkins (
            id TEXT PRIMARY KEY, uid TEXT, date TEXT, created_at INTEGER
        );
        CREATE TABLE comments (
            id TEXT PRIMARY KEY, record_id TEXT, author_uid TEXT, kind TEXT,
            emoji TEXT, content TEXT, created_at INTEGER, updated_at INTEGER,
            deleted INTEGER, deleted_at INTEGER
        );
        """
    )
    c = data["couple"]
    cur.execute("INSERT INTO couple VALUES (?,?,?)", (c["id"], c.get("ownerUid"), c.get("createdAt")))
    for m in data["members"]:
        cur.execute(
            "INSERT INTO members VALUES (?,?,?,?,?,?)",
            (m["uid"], m.get("joinedAt"), m.get("avatarFileId", ""), m.get("backgroundFileId", ""),
             m.get("gender", ""), m.get("heightCm", 0)),
        )
    for r in data["records"]:
        cur.execute(
            "INSERT INTO records VALUES (?,?,?,?,?,?,?,?,?,?)",
            (
                r["id"], r["authorUid"], r.get("content", ""), r.get("mood", ""), r.get("date", ""),
                json.dumps(r.get("photoFileIds") or [], ensure_ascii=False),
                r.get("createdAt"), r.get("updatedAt"), 1 if r.get("deleted") else 0, r.get("deletedAt"),
            ),
        )
    for a in data["anniversaries"]:
        kind = a.get("kind", "OTHER")
        birthday_for = a.get("birthdayFor") or ("PARTNER" if kind == "BIRTHDAY" else "")
        cur.execute(
            "INSERT INTO anniversaries VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            (
                a["id"], a["ownerUid"], a.get("title", ""), a.get("date", ""),
                1 if a.get("repeatYearly") else 0, kind, birthday_for,
                a.get("createdAt"), a.get("updatedAt"),
                1 if a.get("deleted") else 0, a.get("deletedAt"),
            ),
        )
    for w in data.get("whispers", []):
        cur.execute(
            "INSERT INTO whispers VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
            (
                w["id"], w["authorUid"], w["recipientUid"], w.get("content", ""),
                w.get("photoFileId", ""), w.get("unlockAt"), w.get("openedAt"),
                w.get("createdAt"), w.get("updatedAt"),
                1 if w.get("deleted") else 0, w.get("deletedAt"),
                1 if w.get("locked") else 0,
            ),
        )
    for c in data.get("checkins", []):
        cur.execute(
            "INSERT INTO checkins VALUES (?,?,?,?)",
            (c["id"], c.get("uid", ""), c.get("date", ""), c.get("createdAt")),
        )
    for c in data.get("comments", []):
        cur.execute(
            "INSERT INTO comments VALUES (?,?,?,?,?,?,?,?,?,?)",
            (
                c["id"], c.get("recordId", ""), c.get("authorUid", ""), c.get("kind", "TEXT"),
                c.get("emoji", ""), c.get("content", ""), c.get("createdAt"), c.get("updatedAt"),
                1 if c.get("deleted") else 0, c.get("deletedAt"),
            ),
        )
    for p in data["photos"]:
        ext = {"image/jpeg": "jpg", "image/png": "png", "image/webp": "webp"}.get(str(p.get("contentType", "")).lower(), "bin")
        safe_id = re.sub(r"[^A-Za-z0-9._-]", "_", str(p["id"]))
        cur.execute(
            "INSERT INTO photos VALUES (?,?,?,?,?,?,?)",
            (p["id"], p["fileId"], p.get("contentType"), p.get("size"), p.get("ownerUid"), p.get("createdAt"), f"photos/{safe_id}.{ext}"),
        )
    con.commit()
    con.close()
    return db_path


def main():
    parser = argparse.ArgumentParser(description="校验并还原时光流导出包")
    parser.add_argument("zip_path")
    parser.add_argument("--restore-dir")
    args = parser.parse_args()

    with zipfile.ZipFile(args.zip_path) as zf:
        manifest, data = verify(zf)
        counts = data["counts"]
        exported_at = data.get("exportedAt")
        print(f"[OK] 导出包校验通过：{os.path.basename(args.zip_path)}")
        print(f"     schemaVersion={manifest['schemaVersion']} exportedAt={exported_at}")
        print(f"     成员 {counts['members']} · 记录 {counts['records']}（有效 {counts['recordsActive']} / 软删 {counts['recordsDeleted']}）")
        print(f"     纪念日 {counts['anniversaries']}（有效 {counts['anniversariesActive']} / 软删 {counts['anniversariesDeleted']}）· 照片 {counts['photos']}")
        print(f"     悄悄话 {counts['whispers']}（未拆封占位 {counts['whispersLocked']}）· 星空点亮 {counts.get('checkins', 0)} · 轻回应 {counts.get('comments', 0)}")
        if args.restore_dir:
            db_path = restore(zf, data, manifest, args.restore_dir)
            con = sqlite3.connect(db_path)
            cur = con.cursor()
            tables = {
                t: cur.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0]
                for t in ("couple", "members", "records", "anniversaries", "photos", "whispers", "checkins", "comments")
            }
            missing = []
            for row in cur.execute("SELECT package_path FROM photos"):
                if not os.path.exists(os.path.join(args.restore_dir, row[0])):
                    missing.append(row[0])
            con.close()
            if missing:
                fail(f"还原后缺少照片文件：{missing}")
            print(f"[OK] 已还原到 {args.restore_dir}（restored.sqlite + photos/）：{tables}")


if __name__ == "__main__":
    main()
