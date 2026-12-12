// Run with `node --test scripts/check-analytics.cjs`; no npm dependencies required.
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const template = readFileSync(resolve(__dirname, '../src/main/resources/templates/common/ga.html'), 'utf8');
const source = template.match(/<script\b[^>]*>([\s\S]*?)<\/script>/)[1];

function analytics(hostname = 'chinavisamap.com') {
    const listeners = {};
    const scripts = [];
    const document = {
        currentScript: { getAttribute: () => 'chinavisamap.com,www.chinavisamap.com' },
        body: { dataset: { pageKind: 'article', contentId: 'sample-guide' } },
        documentElement: { lang: 'en' },
        referrer: '',
        readyState: 'complete',
        addEventListener: (name, listener) => { listeners[name] = listener; },
        querySelectorAll: () => [],
        createElement: () => ({}),
        head: { appendChild: script => scripts.push(script) }
    };
    const sandbox = { document, URL, location: { hostname, origin: 'https://' + hostname } };
    sandbox.window = sandbox;
    vm.runInNewContext(source, sandbox);
    return {
        scripts,
        click(href, action) {
            const anchor = { href, dataset: action ? { action } : {}, closest: () => null };
            const before = (sandbox.dataLayer || []).length;
            if (listeners.click) listeners.click({ target: { closest: () => anchor } });
            return (sandbox.dataLayer || []).slice(before).filter(entry => entry[0] === 'event');
        }
    };
}

test('official source clicks include the government portal and existing official domains', () => {
    const page = analytics();
    for (const href of [
        'https://www.gov.cn/zhengce/zhengceku/2019-11/04/content_5448320.htm',
        'https://gov.cn/',
        'https://www.nia.gov.cn/',
        'https://cs.mfa.gov.cn/',
        'https://my.china-embassy.gov.cn/',
        'https://newyork.china-consulate.gov.cn/'
    ]) {
        const events = page.click(href);
        assert.equal(events.length, 1, href);
        assert.equal(events[0][1], 'official_source_click');
        assert.equal(events[0][2].content_id, 'sample-guide');
    }
});

test('unrelated and lookalike links are not recorded as official sources', () => {
    const page = analytics();
    for (const href of [
        'https://example.com/',
        'https://www.gov.cn.example.com/',
        'https://fakegov.cn/',
        'https://notnia.gov.cn/',
        'https://chinavisamap.com/articles/example',
        'http://www.gov.cn/'
    ]) assert.equal(page.click(href).length, 0, href);
});

test('explicit link actions take precedence and do not create duplicate events', () => {
    const page = analytics();
    let events = page.click('https://www.gov.cn/', 'official_source_click');
    assert.equal(events.length, 1);
    assert.equal(events[0][1], 'official_source_click');
    events = page.click('https://www.gov.cn/', 'next_step_click');
    assert.equal(events.length, 1);
    assert.equal(events[0][1], 'next_step_click');
});

test('local previews neither load the production SDK nor record clicks', () => {
    const page = analytics('127.0.0.1');
    assert.equal(page.scripts.length, 0);
    assert.equal(page.click('https://www.gov.cn/').length, 0);
});
