// Runs docs/family.sql in a real Postgres (compiled to WebAssembly) and checks every role against it.
import { test, before } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { PGlite } from "@electric-sql/pglite";

const db = new PGlite();
const users = { mum: 1, dad: 2, kid: 3, stranger: 4, dad2: 5, late: 6 };
const uid = (n) => `00000000-0000-0000-0000-00000000000${users[n]}`;
const F = "f" + "a".repeat(22), OTHER = "f" + "b".repeat(22);
const M = (n) => "m" + n.padEnd(22, "0");
const secret = (n) => `secret-of-${n}-which-is-long`;
const hash = (t) => createHash("sha256").update(t).digest("hex");
const later = Date.now() + 86_400_000;
let seq = 0;

before(async () => {
  // The parts Supabase brings along.
  await db.exec(`create role anon; create role authenticated; create schema auth; grant usage on schema auth, public to anon, authenticated;
    create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('app.uid', true), '')::uuid $$; grant execute on function auth.uid() to anon, authenticated;`);
  const rules = readFileSync(new URL("../../docs/family.sql", import.meta.url), "utf8");
  await db.exec(rules);
  await db.exec(rules); // Running it twice has to be harmless.
});

async function as(user, sql, params = []) {
  return db.transaction(async (tx) => {
    await tx.query("select set_config('app.uid', $1, true)", [user ? uid(user) : ""]);
    await tx.exec(`set local role ${user ? "authenticated" : "anon"}`);
    return (await tx.query(sql, params)).rows;
  });
}
const call = async (user, fn, ...args) => (await as(user, `select public.${fn}(${args.map((_, i) => `$${i + 1}`).join(",")}) as r`, args))[0].r;
const write = (user, audience, author = user, family = F) => as(user, "insert into public.family_packets (id, family_id, author, seq, audience, key_id, body, signature) values ($1,$2,$3,$4,$5,'k','b','s') on conflict (family_id, id) do nothing", [`p${++seq}`, family, M(author), seq, audience]);
const sees = async (user) => (await call(user, "family_pull", F, 0)).packets.map((r) => r.audience.replaceAll(/0+$/g, ""));
const refused = (p, why) => assert.rejects(p, why ? new RegExp(why) : undefined);

test("one tap joins, and only once", async () => {
  await call("mum", "family_create", F, M("mum"), secret("mum"));
  await call("mum", "family_create", F, M("mum"), secret("mum"));
  await refused(call("stranger", "family_create", F, M("stranger"), secret("stranger")), "family_taken");
  await refused(call(null, "family_create", OTHER, M("x"), secret("x")));

  await call("mum", "family_invite", F, hash("token-dad"), "ADULT", "locked keys", later);
  await call("mum", "family_invite", F, hash("token-kid"), "CHILD", "locked child keys", later);
  await call("mum", "family_invite", F, hash("token-old"), "ADULT", "x", Date.now() - 1000);
  await refused(call("stranger", "family_join", F, "guess", M("stranger"), secret("stranger")), "invite_unknown");
  await refused(call("stranger", "family_join", F, hash("token-dad"), M("stranger"), secret("stranger")), "invite_unknown");
  await refused(call("stranger", "family_join", F, "token-old", M("stranger"), secret("stranger")), "invite_expired");
  await refused(call("dad", "family_invite", F, hash("mine"), "ADULT", "x", later), "owner_only");

  assert.deepEqual(await call("dad", "family_join", F, "token-dad", M("dad"), secret("dad")), { role: "ADULT", wrapped: "locked keys" });
  await refused(call("stranger", "family_join", F, "token-dad", M("stranger"), secret("stranger")), "invite_used");
  await refused(call("stranger", "family_join", F, "token-dad", M("dad"), secret("stranger")), "invite_used");
  // The answer got lost and the same phone asks again.
  assert.equal((await call("dad", "family_join", F, "token-dad", M("dad"), secret("dad"))).role, "ADULT");
  assert.equal((await call("kid", "family_join", F, "token-kid", M("kid"), secret("kid"))).role, "CHILD");

  await call("mum", "family_invite", F, hash("token-late"), "ADULT", "x", later);
  await call("mum", "family_revoke", F);
  await refused(call("late", "family_join", F, "token-late", M("late"), secret("late")), "invite_expired");
  await refused(call("dad", "family_revoke", F), "owner_only");
});

test("roles are enforced by the database", async () => {
  for (const a of ["all", "adults", "child:" + M("kid"), "keys:" + M("dad"), "keys:" + M("kid")]) await write("mum", a);
  assert.deepEqual(await sees("mum"), ["all", "adults", "child:mkid", "keys:mdad", "keys:mkid"]);
  assert.deepEqual(await sees("dad"), ["all", "adults", "child:mkid", "keys:mdad"]);
  assert.deepEqual(await sees("kid"), ["all", "child:mkid", "keys:mkid"]);
  assert.deepEqual(await call("stranger", "family_pull", F, 0), { role: null, packets: [] });

  await write("dad", "adults"); await write("kid", "child:" + M("kid")); await write("kid", "all");
  await refused(write("kid", "adults")); await refused(write("kid", "child:" + M("dad"))); await refused(write("dad", "keys:" + M("kid")));
  await refused(write("dad", "adults", "mum")); await refused(write("stranger", "all")); await refused(write("dad", "all", "dad", OTHER));
  await refused(call("dad", "family_remove", F, M("kid")), "owner_only"); await refused(call("kid", "family_set_role", F, M("kid"), "ADULT"), "owner_only");
  await refused(call("mum", "family_set_role", F, M("kid"), "OWNER"), "no_such_role");

  for (const sql of ["update public.family_packets set body = 'x'", "delete from public.family_packets", "select * from public.family_devices", "select * from public.family_invites", "select * from public.family_spaces",
    `insert into public.family_devices values ('${F}','${M("x")}','${uid("stranger")}','OWNER','s')`, "select public.family_hash('x')"])
    for (const u of ["mum", "dad", "stranger", null]) await refused(as(u, sql));
  await refused(as(null, "select * from public.family_packets"));
});

test("numbers have no gaps to fall into, and a repeated packet counts once", async () => {
  const again = ["x1", F, M("mum"), ++seq, "all"];
  for (let i = 0; i < 2; i++) await as("mum", "insert into public.family_packets (id, family_id, author, seq, audience, key_id, body, signature) values ($1,$2,$3,$4,$5,'k','b','s') on conflict (family_id, id) do nothing", again);
  const rows = (await call("dad", "family_pull", F, 0)).packets;
  assert.equal(rows.filter((r) => r.id === "x1").length, 1);
  assert.deepEqual(rows.map((r) => r.n), [...rows.map((r) => r.n)].sort((a, b) => a - b));
  assert.deepEqual((await call("dad", "family_pull", F, rows.at(-2).n)).packets.map((r) => r.id), ["x1"]);
  assert.equal((await call("mum", "family_pull", F, 0, 2)).packets.length, 2);
  // Nobody chooses a number.
  await as("mum", "insert into public.family_packets (id, family_id, n, author, seq, audience, key_id, body, signature) values ('x2',$1,1,$2,$3,'all','k','b','s')", [F, M("mum"), ++seq]);
  assert.ok((await call("mum", "family_pull", F, rows.at(-1).n)).packets.some((r) => r.id === "x2"));
});

test("a lost sign-in comes back with the secret, and with nothing else", async () => {
  assert.equal(await call("dad2", "family_reclaim", F, M("dad"), "a wrong secret that is long"), null);
  assert.equal(await call("dad2", "family_reclaim", F, M("dad"), secret("dad")), "ADULT");
  assert.ok((await sees("dad2")).length > 3);
  assert.deepEqual(await sees("dad"), [], "the old sign-in is worth nothing any more");
  await call("dad", "family_reclaim", F, M("dad"), secret("dad"));
});

test("whoever is removed or leaves is out, and the owner takes the family along", async () => {
  await call("mum", "family_set_role", F, M("dad"), "CHILD");
  await refused(write("dad", "adults"));
  await call("mum", "family_set_role", F, M("dad"), "ADULT");
  await call("mum", "family_remove", F, M("dad"));
  assert.deepEqual(await call("dad", "family_pull", F, 0), { role: "REMOVED", packets: [] });
  await refused(write("dad", "adults"));
  await call("mum", "family_set_role", F, M("dad"), "ADULT");
  assert.deepEqual(await sees("dad"), [], "a removed phone stays out");
  assert.equal(await call("dad", "family_reclaim", F, M("dad"), secret("dad")), "REMOVED");
  await call("mum", "family_remove", F, M("mum"));
  assert.ok((await sees("mum")).length > 5, "the owner cannot lock the family out");
  await call("kid", "family_leave", F);
  assert.deepEqual(await sees("kid"), []);
  await call("mum", "family_leave", F);
  for (const t of ["spaces", "devices", "invites", "packets"]) assert.equal((await db.query(`select count(*)::int as c from public.family_${t}`)).rows[0].c, 0, t);
});
