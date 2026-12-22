import assert from 'node:assert/strict';
import { test } from 'node:test';
import { normalize, openLink, refusal, show } from '../src/lib/invitation.ts';

test('reads a code, a pasted link and look-alike letters', () => {
  assert.equal(normalize('7k2m-q8xw-p4rd'), '7K2MQ8XWP4RD');
  assert.equal(normalize('https://volt.hexoria.fr/invitation#7K2MQ8XWP4RD'), '7K2MQ8XWP4RD');
  assert.equal(normalize('OIL0 0000 0000'), '011000000000');
  for (const bad of ['', '#', '7K2M', '7K2MQ8XWP4RDX', '7K2MQ8XWP4R<', 'UUUUUUUUUUUU']) assert.equal(normalize(bad), null, bad);
});

test('shows groups of four and hands the code to the app beside its link', () => {
  assert.equal(show('7K2MQ8XWP4RD'), '7K2M-Q8XW-P4RD');
  assert.match(openLink('7K2MQ8XWP4RD'), /^intent:\/\/volt\.hexoria\.fr\/invitation#Intent;.*;S\.code=7K2MQ8XWP4RD;end$/);
});

test('an unknown refusal is not blamed on the invitation', () => {
  assert.match(refusal('internal'), /serveur/);
  assert.match(refusal('expired'), /expiré/);
});
