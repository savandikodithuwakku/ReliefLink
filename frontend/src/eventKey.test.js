import assert from 'node:assert/strict';
import { test } from 'node:test';
import { eventKey } from './eventKey.js';

test('event keys distinguish stock changes for the same inventory item', () => {
  const before = { topic: 'stock', id: 'RC-GALLE:WATER', available: 25, reserved: 0 };
  const after = { topic: 'stock', id: 'RC-GALLE:WATER', available: 5, reserved: 20 };

  assert.notEqual(eventKey(before), eventKey(after));
});

test('event keys distinguish alerts without an id or timestamp field', () => {
  const incidentAlert = { topic: 'alerts', kind: 'ALERT', alertId: 'AL-1', alertType: 'URGENT_INCIDENT' };
  const stockAlert = { topic: 'alerts', kind: 'ALERT', alertId: 'AL-2', alertType: 'STOCK_LOW' };

  assert.notEqual(eventKey(incidentAlert), eventKey(stockAlert));
});

test('event keys remain stable for identical event payloads', () => {
  const event = { topic: 'supplies', id: 'SUP-001', status: 'DELIVERED' };

  assert.equal(eventKey(event), eventKey({ ...event }));
});
