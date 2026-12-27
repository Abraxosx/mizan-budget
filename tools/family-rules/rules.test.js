// Runs docs/supabase.sql in a real Postgres (compiled to WebAssembly) and checks every role against it.
import { test, before } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { PGlite } from "@electric-sql/pglite";

const db = new PGlite();
const users = { mum: 1, dad: 2, kid: 3, stranger: 4 };
const uid = (n) => `00000000-0000-0000-0000-00000000000${users[n]}`;
const later = Date.now() + 86_400_000;
let seq = 0;

before(async () => {
  // The parts Supabase brings along.
  await db.exec(`create role anon; create role authenticated; create schema auth; grant usage on schema auth, public to anon, authenticated;
    create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('app.uid', true), '')::uuid $$; grant execute on function auth.uid() to anon, authenticated;`);
  const rules = readFileSync(new URL("../../docs/supabase.sql", import.meta.url), "utf8");
  await db.exec(rules);
  await db.exec(rules); // Pasting it twice has to be harmless.
});

async function as(user, sql, params = []) {
  return db.transaction(async (tx) => {
    await tx.query("select set_config('app.uid', $1, true)", [user ? uid(user) : ""]);
    await tx.exec(`set local role ${user ? "authenticated" : "anon"}`);
    return (await tx.query(sql, params)).rows;
  });
}
const call = (user, fn, ...args) => as(user, `select public.${fn}(${args.map((_, i) => `$${i + 1}`).join(",")})`, args);
const write = (user, audience, author = user, family = "fam") => as(user, "insert into public.family_packets (id, family_id, author, seq, audience, key_id, body, signature) values ($1,$2,$3,$4,$5,'k','b','s') on conflict (id) do nothing", [`p${++seq}`, family, author, seq, audience]);
const sees = async (user) => (await as(user, "select audience from public.family_packets order by n")).map((r) => r.audience);
const refused = (p) => assert.rejects(p);

test("roles are enforced by the database", async () => {
  await call("mum", "create_family", "fam", "mum");
  await call("mum", "create_family", "fam", "mum");
  await refused(call("stranger", "create_family", "fam", "stranger"));
  await refused(call(null, "create_family", "x", "x"));

  await refused(call("dad", "request_join", "fam", "guess", "dad"));
  await call("mum", "add_invite", "fam", "h1", later);
  await call("mum", "add_invite", "fam", "h2", later);
  await call("mum", "add_invite", "fam", "old", 5);
  await refused(call("stranger", "request_join", "fam", "old", "stranger"));
  await call("dad", "request_join", "fam", "h1", "dad");
  await refused(call("stranger", "request_join", "fam", "h1", "stranger"));
  await call("kid", "request_join", "fam", "h2", "kid");

  for (const a of ["all", "adults", "child:kid", "keys:dad", "keys:kid"]) await write("mum", a);
  assert.deepEqual(await sees("dad"), ["keys:dad"]);
  await refused(write("dad", "adults"));
  await write("dad", "join");
  await refused(call("dad", "admit_member", "fam", "dad", "ADULT"));
  await call("mum", "admit_member", "fam", "dad", "ADULT");
  await refused(call("mum", "admit_member", "fam", "kid", "OWNER"));
  await call("mum", "admit_member", "fam", "kid", "CHILD");

  assert.deepEqual(await sees("mum"), ["all", "adults", "child:kid", "keys:dad", "keys:kid", "join"]);
  assert.deepEqual(await sees("dad"), ["all", "adults", "child:kid", "keys:dad", "join"]);
  assert.deepEqual(await sees("kid"), ["all", "child:kid", "keys:kid"]);
  assert.deepEqual(await sees("stranger"), []);

  await write("dad", "adults"); await write("kid", "child:kid"); await write("kid", "all");
  await refused(write("kid", "adults")); await refused(write("kid", "child:other")); await refused(write("dad", "keys:kid"));
  await refused(write("dad", "adults", "mum")); await refused(write("stranger", "all")); await refused(write("dad", "all", "dad", "other"));
  await refused(call("dad", "expel_member", "fam", "kid")); await refused(call("kid", "add_invite", "fam", "h", later));

  for (const sql of ["update public.family_packets set body = 'x'", "delete from public.family_packets", "select * from public.family_devices", "select * from public.family_invites", "insert into public.family_devices values ('fam','x','" + uid("stranger") + "','OWNER')"])
    for (const u of ["mum", "dad", "stranger", null]) await refused(as(u, sql));
  await refused(as(null, "select * from public.family_packets"));

  // The same packet a second time, as after a lost connection, and paging from a cursor.
  const again = ["x1", "fam", "mum", ++seq, "all"];
  for (let i = 0; i < 2; i++) await as("mum", "insert into public.family_packets (id, family_id, author, seq, audience, key_id, body, signature) values ($1,$2,$3,$4,$5,'k','b','s') on conflict (id) do nothing", again);
  const rows = await as("dad", "select n, id from public.family_packets where family_id = 'fam' order by n");
  assert.equal(rows.filter((r) => r.id === "x1").length, 1);
  assert.deepEqual((await as("dad", "select id from public.family_packets where family_id = 'fam' and n > $1 order by n", [rows.at(-2).n])).map((r) => r.id), ["x1"]);

  await call("mum", "expel_member", "fam", "dad");
  assert.deepEqual(await sees("dad"), []);
  await refused(write("dad", "adults"));
  await call("mum", "admit_member", "fam", "dad", "ADULT");
  assert.deepEqual(await sees("dad"), [], "a removed device stays out");
  await call("mum", "expel_member", "fam", "mum");
  assert.ok((await sees("mum")).length > 5, "the owner cannot lock the family out");
});
