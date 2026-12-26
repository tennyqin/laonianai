// Local browser checks only. Capture composers and clipboard payloads without publishing anything.
const assert = require('node:assert/strict');
const pw = require('playwright');
const base = new URL(process.argv[2] || 'http://127.0.0.1:8080');
assert(['localhost','127.0.0.1'].includes(base.hostname));
const engine = process.argv[3] || 'chromium';
const host = 'https://chinavisamap.com';
const article = '/articles/hainan-visa-free-30-days-guangzhou-transfer';

(async () => {
    const browser = engine==='webkit' ? await pw.webkit.launch() :
        await pw.chromium.launch(engine==='edge'?{channel:'msedge'}:{});
    try {
        const p=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true,locale:'en-US'});
        const errors=[];
        p.on('pageerror',err=>errors.push(err.message));
        await p.route('**/*',r=>new URL(r.request().url()).origin===base.origin?r.continue():r.abort());
        await p.addInitScript(()=>{
            window.report={opened:[],copied:[],native:[],events:[]};
            window.visaTrack=(event,data)=>window.report.events.push({event,...data});
            window.open=(...args)=>window.report.opened.push(args);
            Object.defineProperties(navigator,{
                share:{value:async data=>window.report.native.push(data)},
                canShare:{value:()=>true},
                clipboard:{value:{writeText:async text=>{
                    if(window.denied)throw new Error('denied');
                    window.report.copied.push(text);
                }}}
            });
        });
        async function go(path) {
            assert.equal((await p.goto(new URL(path,base).href)).status(),200);
            assert.equal(await p.locator('#share-sheet').count(),1);
        }
        const visible=selector=>p.waitForSelector(selector,{state:'visible'});
        const hidden=selector=>p.waitForSelector(selector,{state:'hidden'});
        async function checkPanel(source,pathname) {
            const button=source==='header'?'.share-trigger':'[data-share-source="'+source+'"]';
            await p.click(button);
            await visible('#share-sheet[open]');
            await p.click('#share-sheet .share-copy');
            await p.waitForFunction(()=>document.querySelector('#share-sheet .share-status').textContent);
            const snapshot=await p.evaluate(()=>window.report);
            assert.equal(snapshot.copied.at(-1),host+pathname);
            assert.equal(snapshot.events.at(-1).share_source,source);
            assert.equal(snapshot.events.at(-1).event,'share_copy');
            const mail=new URL(await p.getAttribute('.share-mail','href'));
            assert.equal(mail.protocol,'mailto:');
            assert.equal(mail.searchParams.get('body'),host+pathname);
            await p.click('#share-sheet [data-network="reddit"]');
            const [url,target,rel]=await p.evaluate(()=>window.report.opened.at(-1));
            assert.equal(new URL(url).origin,'https://www.reddit.com');
            assert.equal(new URL(url).searchParams.get('url'),host+pathname);
            assert.equal(target,'_blank');
            assert.equal(rel,'noopener,noreferrer');
            await p.click('.share-native');
            await hidden('#share-sheet');
            await p.waitForFunction(selector=>document.activeElement===document.querySelector(selector),button);
            const report=await p.evaluate(()=>window.report);
            assert.equal(report.native.at(-1).url,host+pathname);
            assert.equal(report.events.at(-1).share_source,source);
            assert.doesNotMatch(JSON.stringify(report.events.filter(e=>e.event.startsWith('share_'))),/PRIVATE|2027-|country=|entryDate/);
        }

        const pathname=article+'?lang=en';
        await go(pathname+'&country=us&entryDate=2027-01-02&keyword=PRIVATE#dummy');
        await checkPanel('header',pathname);
        for (const network of ['whatsapp','facebook','x','telegram']) {
            await p.click('.article-share [data-network="'+network+'"]');
            const report=await p.evaluate(()=>window.report);
            const dest=new URL(report.opened.at(-1)[0]);
            const key={whatsapp:'text',facebook:'u',x:'url',telegram:'url'}[network];
            assert.equal(dest.searchParams.get(key).split('\n').at(-1),host+pathname);
            assert.equal(report.events.at(-1).share_source,'article_end');
            assert.equal(report.events.at(-1).action,network);
        }
        await p.click('.share-quick-copy');
        await p.waitForFunction(()=>document.querySelector('.article-share .share-status').textContent);
        assert.equal(await p.evaluate(()=>window.report.copied.at(-1)),host+pathname);
        await checkPanel('article_end',pathname);
        await p.evaluate(()=>window.denied=true);
        await p.click('.share-quick-copy');
        await visible('.share-manual');
        assert.equal(await p.inputValue('.share-manual'),host+pathname);
        await p.click('.share-close');
        await p.click('[data-save="article"]');
        await go('/?lang=zh');
        await p.click('#resume-plan button');
        assert.equal(await p.getAttribute('#plan-items a','href'),article+'?lang=zh');
        await p.click('#plan-items a');
        await visible('[data-save="article"][aria-pressed=true]');
        await p.click('[data-save="article"]');
        assert.equal(await p.evaluate(()=>localStorage.getItem('cvm:trip:v1')),null);

        await go('/city/shanghai?lang=en&country=us');
        await checkPanel('city_title','/city/shanghai?lang=en');
        await p.evaluate(()=>scrollTo(0,2200));
        await p.waitForFunction(()=>scrollY>=2100);
        await hidden('.travel-bar');
        await p.evaluate(()=>scrollBy(0,-300));
        await visible('.travel-bar');
        await p.click('.travel-save');
        await visible('[data-save="city"][aria-pressed=true]');
        await checkPanel('mobile_bar','/city/shanghai?lang=en');
        await p.click('.travel-start');
        await p.waitForURL('**#time-plan');
        await hidden('.travel-bar');
        await go('/routes/shanghai-suzhou-hangzhou?lang=en&country=us');
        await checkPanel('route_title','/routes/shanghai-suzhou-hangzhou?lang=en');
        await p.selectOption('#trip-origin','JP');
        await p.selectOption('#trip-destination','KR');
        await p.click('#multi-trip [type=submit]');
        await checkPanel('route_result','/routes/shanghai-suzhou-hangzhou?lang=en');
        await go('/country/us/transit?lang=en');
        await checkPanel('policy_summary','/country/us/transit?lang=en');
        await go('/articles/calculate-visafree-stay-days-china?lang=en#article-trip-tool');
        await p.selectOption('#article-passport-country','france');
        await p.fill('#plan-entry','2027-01-12');
        await p.click('.stay-submit');
        await checkPanel('date_result','/articles/calculate-visafree-stay-days-china?lang=en');
        await p.click('#stay-result [data-action=checker_open]');
        await p.selectOption('#purpose','tourism');
        await p.selectOption('#passport','ordinary');
        await p.fill('#days','7');
        await p.check('#passportValid');
        await p.click('#check-btn');
        await checkPanel('checker_result','/country/france?lang=en');
        await p.click('#edit-check');
        await hidden('.share-result');
        await p.click('#check-btn');
        await visible('.share-result');
        assert.equal(await p.locator('.share-result').count(),1);
        assert.deepEqual(errors,[]);
        console.log(engine+' contextual sharing, link privacy, save and mobile navigation passed');
    } finally {
        await browser.close();
    }
})().catch(err=>{ console.error(err);process.exitCode=1; });
