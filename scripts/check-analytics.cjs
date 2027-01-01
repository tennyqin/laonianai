// Run with `node --test scripts/check-analytics.cjs`; no npm dependencies required.
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const template = readFileSync(resolve(__dirname, '../src/main/resources/templates/common/ga.html'), 'utf8');
const source = template.match(/<script\b[^>]*>([\s\S]*?)<\/script>/)[1];

function analytics(hostname = 'chinavisamap.com', pageKind = 'article') {
    const listeners = {};
    const scripts = [];
    const document = {
        currentScript: { getAttribute: () => 'chinavisamap.com,www.chinavisamap.com' },
        body: { dataset: { pageKind, contentId: 'sample-guide' } },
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
        scripts, listeners, events: () => (sandbox.dataLayer || []).filter(entry => entry[0] === 'event'),
        document,
        track(name, params) {
            sandbox.visaTrack(name, params);
            return sandbox.dataLayer.at(-1)[2];
        },
        click(href, action, extra = {}) {
            const anchor = { href, dataset: action ? { action, ...extra } : {}, closest: () => null };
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

test('city actions identify the selected city and strip private form values', () => {
    const page = analytics();
    page.document.body.dataset = { pageKind:'cities' };
    assert.equal(page.click('/city/shanghai', 'city_open', {city:'shanghai'})[0][2].city_slug, 'shanghai');
    page.document.body.dataset = { pageKind:'city', contentId:'beijing' };
    const event = page.track('city_copy_place', {place:'private',entryDate:'2026-12-25'});
    assert.equal(event.city_slug, 'beijing');
    assert.equal(event.place, undefined);
    assert.equal(event.entryDate, undefined);
});

test('checker can attribute the previous city page without leaking the query or history', () => {
    const page = analytics();
    page.document.referrer = 'https://chinavisamap.com/city/sanya?lang=en&country=us#entry';
    const event = page.track('date_calculation_complete', {stays:'private',route:'hainan'});
    assert.equal(event.entry_page_kind, 'city');
    assert.equal(event.entry_content_id, 'sanya');
    assert.equal(event.route, 'hainan');
    assert.doesNotMatch(JSON.stringify(event), /private|country=|#entry/);
    page.document.referrer = 'https://example.com/city/sanya';
    assert.equal(page.track('checker_start').entry_page_kind, undefined);
});

test('itinerary events keep the referring guide but omit form and query values', () => {
    const page = analytics();
    page.document.referrer = 'https://chinavisamap.com/routes/haikou-sanya?lang=en&country=us#city-trip';
    page.document.body.dataset = { pageKind:'city', contentId:'haikou' };
    const event = page.track('city_trip_complete', {
        route:'multi_city', tool_task:'city_trip', result_reason:'pending',
        entryDate:'2027-09-01', origin:'JP', destination:'KR', cities:['private'], entryPort:'private'
    });
    assert.equal(event.entry_page_kind, 'itinerary');
    assert.equal(event.entry_content_id, 'haikou-sanya');
    assert.equal(event.city_slug, 'haikou');
    assert.equal(event.tool_task, 'city_trip');
    assert.doesNotMatch(JSON.stringify(event), /JP|KR|private|country=|2027-09|#city-trip/);
});

test('map and itinerary links identify the destination once', () => {
    const page = analytics();
    page.document.body.dataset = { pageKind:'cities' };
    const map = page.click('/city/harbin', 'city_map_open', {city:'harbin'});
    assert.equal(map.length, 1);
    assert.equal(map[0][2].city_slug, 'harbin');
    const trip = page.click('/routes/chengdu-chongqing','itinerary_open',{route:'chengdu-chongqing'});
    assert.equal(trip.length, 1);
    assert.equal(trip[0][2].route,'chengdu-chongqing');
});

test('visible city input is recorded once and synthetic input is ignored', () => {
    const city = analytics('chinavisamap.com', 'city');
    city.listeners.pointerdown({type:'pointerdown',isTrusted:false});
    city.document.hidden=true;
    city.listeners.keydown({type:'keydown',isTrusted:true});
    assert.equal(city.events().length,0);
    city.document.hidden=false;
    city.listeners.wheel({type:'wheel',isTrusted:true});
    city.listeners.touchstart({type:'touchstart',isTrusted:true});
    assert.equal(city.events().length,1);
    assert.equal(city.events()[0][1],'city_interaction');
    assert.equal(city.events()[0][2].action,'wheel');
});

test('trip and recommendation events keep only public context', () => {
    const page=analytics();
    const info=page.track('trip_save',{tool_task:'saved_trip',action:'notes',hotel:'private',dates:'2027-01-13',tasks:'private'});
    assert.equal(info.tool_task,'saved_trip');
    assert.doesNotMatch(JSON.stringify(info),/private|2027-01/);
    assert.equal(page.click('/city/beijing','result_city_open',{city:'beijing'})[0][2].city_slug,'beijing');
    assert.equal(page.click('/routes/haikou-sanya','result_route_open',{route:'haikou-sanya'})[0][2].route,'haikou-sanya');
});

test('share attribution separates the platform from the button placement', () => {
    const page=analytics();
    for (const source of ['article_end','checker_result','city_title','mobile_bar']) {
        const event=page.track('share_select',{share_source:source,action:'whatsapp',url:'private',title:'private'});
        assert.equal(event.share_source,source);
        assert.equal(event.action,'whatsapp');
        assert.doesNotMatch(JSON.stringify(event),/private/);
    }
});

test('production analytics SDK waits for page load and an idle slot', () => {
    const listeners = {};
    const scripts = [];
    let idle;
    const document = {
        currentScript: { getAttribute: () => 'chinavisamap.com,www.chinavisamap.com' },
        body: { dataset: { pageKind: 'article' } },
        documentElement: { lang: 'en' },
        referrer: '',
        readyState: 'loading',
        addEventListener: () => {},
        querySelectorAll: () => [],
        createElement: () => ({}),
        head: { appendChild: script => scripts.push(script) }
    };
    const sandbox = {
        document,
        URL,
        location: { hostname: 'chinavisamap.com', origin: 'https://chinavisamap.com' },
        addEventListener: (name, listener) => { listeners[name] = listener; },
        requestIdleCallback: callback => { idle = callback; }
    };
    sandbox.window = sandbox;
    vm.runInNewContext(source, sandbox);
    assert.equal(scripts.length, 0);
    listeners.load();
    assert.equal(scripts.length, 0);
    idle();
    assert.equal(scripts.length, 1);
    assert.equal(scripts[0].src, 'https://www.googletagmanager.com/gtag/js?id=G-829K3T2NNP');
});

test('affiliate clicks record the product and placement without extra link data', () => {
    const page = analytics('chinavisamap.com', 'city');
    const events = page.click('https://affiliate.klook.com/redirect?aid=150588', 'affiliate_click', {
        affiliateProduct: 'zhangjiajie-national-forest-park-ticket',
        affiliatePlacement: 'city_partner_offers',
        email: 'private'
    });
    assert.equal(events.length, 1);
    assert.equal(events[0][1], 'affiliate_click');
    assert.equal(events[0][2].affiliate_product, 'zhangjiajie-national-forest-park-ticket');
    assert.equal(events[0][2].affiliate_placement, 'city_partner_offers');
    assert.equal(events[0][2].page_kind, 'city');
    assert.doesNotMatch(JSON.stringify(events[0][2]), /private/);
});
