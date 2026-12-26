(() => {
    'use strict';
    const zh = document.documentElement.lang === 'zh';
    const text = (en, cn) => zh ? cn : en;
    const track = (event, values) => window.visaTrack?.(event, values);
    const form = document.getElementById('guide-search');
    if (form) {
        form.addEventListener('submit', () => {
            const value = form.elements.keyword.value.trim();
            form.elements.keyword.value = value;
            track('guide_filter', {action:value ? 'search' : 'filter', city_slug:form.elements.city.value});
        });
        // Keep empty fields out of bookmarks. All navigation also works without JS.
        form.addEventListener('formdata', e => {
            for (const key of ['category','city','keyword']) if (!e.formData.get(key)) e.formData.delete(key);
        });
        return;
    }

    const article = document.querySelector('.article-content');
    if (!article) return;
    if (document.referrer) {
        const ref = new URL(document.referrer);
        if (ref.origin === location.origin && ref.pathname === '/articles') {
            const back = new URL('/articles',location.origin);
            back.searchParams.set('lang',document.documentElement.lang);
            for (const key of ['keyword','city','category','page','size']) {
                if (ref.searchParams.get(key)) back.searchParams.set(key,ref.searchParams.get(key));
            }
            back.hash = 'read-' + document.body.dataset.contentId;
            document.querySelectorAll('[data-return-guides]').forEach(link => link.href=back.href);
        }
    }

    const headings = [...article.querySelectorAll('h2,h3')];
    if (headings.length >= 5 || (headings.length >= 3 && article.textContent.length > (zh ? 500 : 1900))) {
        const toc = document.createElement('details');
        toc.className = 'guide-toc';
        const summary = document.createElement('summary');
        summary.textContent = text('On this page','本文目录');
        const list = document.createElement('ol');
        headings.forEach((h,index)=>{
            const link = document.createElement('a');
            h.id ||= 'guide-section-' + (index+1);
            link.href = '#' + h.id;
            link.textContent = h.textContent;
            link.dataset.action='guide_section_open';
            const item = document.createElement('li');
            item.append(link);
            list.append(item);
        });
        toc.append(summary,list);
        article.before(toc);
    }
    const tool = document.querySelector('details#article-trip-tool');
    function revealTool() {
        if (tool && location.hash === '#article-trip-tool') {
            tool.open=true;
            tool.scrollIntoView();
        }
    }
    window.addEventListener('hashchange',revealTool);
    document.querySelectorAll('a[href="#article-trip-tool"]').forEach(a=>a.addEventListener('click',()=>{
        if (tool) tool.open=true;
    }));
    revealTool();

    article.querySelectorAll('blockquote').forEach(box=>{
        const phrase = box.textContent.trim();
        if (!/[\u4e00-\u9fff]/.test(phrase)) return;
        const button = document.createElement('button');
        button.type='button';
        button.className='copy-phrase';
        const label=text('Copy Chinese text','复制中文短句');
        button.textContent=label;
        const status=document.createElement('span');
        status.setAttribute('role','status');
        const line=document.createElement('span');
        line.lang='zh';
        line.textContent=phrase;
        box.replaceChildren(line,button,status);
        let timer;
        button.addEventListener('click',async()=>{
            clearTimeout(timer);
            try {
                await navigator.clipboard.writeText(phrase);
                status.textContent=text('Copied','已复制');
                track('guide_phrase_copy',{action:'copy'});
            } catch {
                const range=document.createRange();
                range.selectNodeContents(line);
                const selection=window.getSelection();
                selection.removeAllRanges();
                selection.addRange(range);
                status.textContent=text('Select and copy the Chinese text above.','请选中上方中文短句手动复制。');
            }
            timer=setTimeout(()=>{status.textContent='';},4000);
        });
    });

    article.querySelectorAll('table').forEach(table=>{
        const wrap=document.createElement('div');
        wrap.className='table-scroll';
        table.before(wrap);
        wrap.append(table);
        const labels=[...table.querySelectorAll('thead th')].map(th=>th.textContent.trim());
        if (!labels.length || [...table.rows].some(r=>r.cells.length!==labels.length)) return;
        for (const row of table.querySelectorAll('tbody tr')) {
            [...row.cells].forEach((td,i)=>td.dataset.column=labels[i]);
        }
        table.classList.add('mobile-rows');
    });

    for (const link of article.querySelectorAll('a[href]')) {
        if (link.dataset.action || link.origin!==location.origin) continue;
        const [,kind,slug]=link.pathname.split('/');
        if (kind==='city') Object.assign(link.dataset,{action:'city_open',city:slug});
        else if (kind==='routes') Object.assign(link.dataset,{action:'itinerary_open',route:slug});
        else if (kind==='articles' && slug) Object.assign(link.dataset,{action:'related_guide_open',guide:slug});
        else if (kind==='country') Object.assign(link.dataset,{action:'article_country_open',countryCode:slug});
    }

    // Once per document, after 15 visible seconds and reaching the last paragraph.
    if (!window.visaTrack || !window.IntersectionObserver || !article.lastElementChild) return;
    let visible=0, reached=false;
    const observer=new IntersectionObserver(entries=>{
        if (!document.hidden && entries.some(e=>e.isIntersecting)) reached=true;
    });
    observer.observe(article.lastElementChild);
    const ticker=setInterval(()=>{
        if (document.hidden) return;
        if (++visible >= 15 && reached) {
            clearInterval(ticker);
            observer.disconnect();
            track('guide_read',{action:'end_and_15s'});
        }
    },1000);
})();
