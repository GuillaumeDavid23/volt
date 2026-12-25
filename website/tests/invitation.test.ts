import assert from 'node:assert/strict';
import { test } from 'node:test';
import { device, maps, normalize, openLink, refusal, show } from '../src/lib/invitation.ts';

test('reads a code, a pasted link and look-alike letters', () => {
  assert.equal(normalize('7k2m-q8xw-p4rd'), '7K2MQ8XWP4RD');
  assert.equal(normalize('https://volt.hexoria.fr/invitation#7K2MQ8XWP4RD'), '7K2MQ8XWP4RD');
  assert.equal(normalize('OIL0 0000 0000'), '011000000000');
  for (const bad of ['', '#', '7K2M', '7K2MQ8XWP4RDX', '7K2MQ8XWP4R<', 'UUUUUUUUUUUU']) assert.equal(normalize(bad), null, bad);
});

test('shows groups of four and hands the code to the app beside its link', () => {
  assert.equal(show('7K2MQ8XWP4RD'), '7K2M-Q8XW-P4RD');
  assert.match(openLink('7K2MQ8XWP4RD', true), /;package=fr\.hexoria\.volt;/);
  assert.match(openLink('7K2MQ8XWP4RD', false), /;package=fr\.hexoria\.volt\.debug;/);
  assert.match(openLink('7K2MQ8XWP4RD', true), /^intent:\/\/volt\.hexoria\.fr\/invitation#Intent;.*;S\.code=7K2MQ8XWP4RD;end$/);
});

test('the maps proposed go to the app with the code, and nothing else does', () => {
  const link = 'https://volt.hexoria.fr/invitation#7K2MQ8XWP4RD.80.2a';
  assert.equal(normalize(link), '7K2MQ8XWP4RD');
  assert.equal(maps(link), '.80.2A');
  assert.equal(maps('#7K2MQ8XWP4RD.80;S.x=1.é.62'), '.62');
  assert.equal(maps('7K2MQ8XWP4RD'), '');
  assert.match(openLink('7K2MQ8XWP4RD', true, maps(link)), /;S\.code=7K2MQ8XWP4RD\.80\.2A;end$/);
});

test('the page knows an iPad that says it is a Mac', () => {
  assert.equal(device('Mozilla/5.0 (Linux; Android 16; SM-S948B)'), 'android');
  assert.equal(device('Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X)'), 'ios');
  assert.equal(device('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)', 5), 'ios');
  assert.equal(device('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)', 0), 'computer');
});

test('an unknown refusal is not blamed on the invitation', () => {
  assert.match(refusal('internal'), /serveur/);
  assert.match(refusal('expired'), /expiré/);
});
