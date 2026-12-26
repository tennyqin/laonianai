(() => {
    'use strict';

    const trigger = document.querySelector('.share-trigger');
    const sheet = document.getElementById('share-sheet');
    const canonical = document.querySelector('link[rel="canonical"]');
    if (!trigger || !sheet || !canonical) return;

    const labels = {
        en: {
            email:'Email', guide:'Share guide', itinerary:'Share itinerary', together:'Traveling together?',
            share: 'Share', heading: 'Share this page', close: 'Close', more: 'More apps',
            copy: 'Copy link', copied: 'Link copied', link: 'Page link',
            manual: 'Select and copy the link below.',
            notice: 'Your dates and form answers are left out.'
        },
        zh: {
            email:'电子邮件', guide:'分享指南', itinerary:'分享路线', together:'和朋友一起出行？',
            share: '分享', heading: '分享此页', close: '关闭', more: '更多应用',
            copy: '复制链接', copied: '链接已复制', link: '页面链接',
            manual: '请手动复制下方链接。', notice: '仅分享公开页面，不含出行日期和表单填写内容。'
        },
        ja: {
            email:'メール', guide:'ガイドを共有', together:'一緒に旅行しますか？',
            share: '共有', heading: 'このページを共有', close: '閉じる', more: '他のアプリ',
            copy: 'リンクをコピー', copied: 'コピーしました', link: 'ページのリンク',
            manual: '下のリンクをコピーしてください。', notice: '旅行日やフォームの入力内容は共有されません。'
        },
        ko: {
            email:'이메일', guide:'가이드 공유', together:'함께 여행하시나요?',
            share: '공유', heading: '이 페이지 공유', close: '닫기', more: '다른 앱',
            copy: '링크 복사', copied: '링크를 복사했습니다', link: '페이지 링크',
            manual: '아래 링크를 복사하세요.', notice: '여행 날짜와 입력한 정보는 공유되지 않습니다.'
        },
        th: {
            email:'อีเมล', guide:'แชร์คู่มือ', together:'เดินทางด้วยกันไหม?',
            share: 'แชร์', heading: 'แชร์หน้านี้', close: 'ปิด', more: 'แอปอื่น ๆ',
            copy: 'คัดลอกลิงก์', copied: 'คัดลอกลิงก์แล้ว', link: 'ลิงก์ของหน้านี้',
            manual: 'โปรดคัดลอกลิงก์ด้านล่าง', notice: 'ไม่รวมวันที่เดินทางและข้อมูลที่กรอกในแบบฟอร์ม'
        }
    };
    const copy = labels[document.documentElement.lang] || labels.en;
    const get = selector => sheet.querySelector(selector);
    const close = get('.share-close');
    const native = get('.share-native');
    const manual = get('.share-manual');
    const status = get('.share-status');
    const preview = get('.share-preview img');
    const title = document.querySelector('meta[property="og:title"]').content;

    // Use server-rendered public metadata. Do not forward the current query, form fields or arbitrary fragments.
    const source = new URL(canonical.href);
    if (source.origin !== 'https://chinavisamap.com') return;
    const page = new URL(source.pathname, source.origin);
    const lang = source.searchParams.get('lang');
    if (lang === 'en' || lang === 'zh') page.searchParams.set('lang', lang);
    const number = source.searchParams.get('page');
    if (page.pathname === '/articles' && /^[1-9][0-9]*$/.test(number)) page.searchParams.set('page', number);

    const anchors = new Set(['#visa-map', '#routes', '#article-trip-tool', '#transit', '#hainan',
        '#unilateral', '#mutual', '#group-visa-free', '#comparison', '#visa-application']);
    function publicLink(position) {
        const target = new URL(page);
        if (position === 'header' && anchors.has(location.hash) && document.getElementById(location.hash.slice(1))) {
            target.hash = location.hash;
        }
        return target.href;
    }

    function networkLink(network, url) {
        const link = encodeURIComponent(url);
        const text = encodeURIComponent(title);
        switch (network) {
            case 'whatsapp': return 'https://wa.me/?text=' + text + '%0A' + link;
            case 'facebook': return 'https://www.facebook.com/sharer/sharer.php?u=' + link;
            case 'x': return 'https://x.com/intent/tweet?text=' + text + '&url=' + link;
            case 'reddit': return 'https://www.reddit.com/submit?url=' + link + '&title=' + text;
            case 'telegram': return 'https://t.me/share/url?url=' + link + '&text=' + text;
        }
    }
    function track(event, action, position) {
        if (typeof window.visaTrack === 'function') window.visaTrack(event, {action, share_source:position});
    }
    function showLink(url) {
        manual.hidden = false;
        manual.value = url;
        manual.focus();
        manual.select();
        status.textContent = copy.manual;
    }

    trigger.setAttribute('aria-label', copy.share);
    trigger.title = copy.share;
    trigger.querySelector('span').textContent = copy.share;
    sheet.querySelectorAll('[data-label]').forEach(node => node.textContent = copy[node.dataset.label]);
    close.setAttribute('aria-label', copy.close);
    manual.setAttribute('aria-label', copy.link);
    get('.share-preview strong').textContent = title;

    let active;
    const mail = get('.share-mail');
    function openSheet(opener, position, manualCopy = false) {
        const payload = {title, url:publicLink(position)};
        if (typeof sheet.showModal !== 'function') {
            window.prompt(copy.copy, payload.url);
            return;
        }
        active = {opener, position, payload};
        status.textContent = '';
        manual.hidden = true;
        native.hidden = true;
        try {
            native.hidden = !(navigator.share && (!navigator.canShare || navigator.canShare(payload)));
        } catch { /* Copy and normal links remain available. */ }
        mail.href='mailto:?subject='+encodeURIComponent(title.replace(/[\r\n]+/g,' '))+'&body='+encodeURIComponent(payload.url);
        if (!preview.hasAttribute('src')) {
            const path = new URL(document.querySelector('meta[property="og:image"]').content).pathname;
            const city = path.match(/^\/cities\/([a-z-]+)\.webp$/);
            preview.onerror = () => { preview.hidden = true; };
            preview.src = '/cities/' + (city ? city[1] : 'zhangjiajie') + '-card.webp';
        }
        document.querySelector('.site-nav-toggle[aria-expanded="true"]')?.click();
        document.querySelectorAll('.site-header details[open]').forEach(menu=>menu.open=false);
        sheet.showModal();
        track('share_open',position,position);
        if (manualCopy) showLink(payload.url);
    }
    trigger.addEventListener('click',()=>openSheet(trigger,'header'));
    close.addEventListener('click', () => sheet.close());
    sheet.addEventListener('click', event => {
        if (event.target === sheet) sheet.close();
    });
    sheet.addEventListener('close', () => {
        if (sheet.open) return;
        const opener=active?.opener;
        active=null;
        (opener?.getClientRects().length ? opener : trigger).focus({preventScroll:true});
    });

    function launch(network,url,position) {
        const destination=networkLink(network,url);
        if (!destination) return;
        window.open(destination, '_blank', 'noopener,noreferrer');
        // Opening a composer does not confirm that the visitor posted.
        track('share_select',network,position);
    }
    sheet.querySelectorAll('[data-network]').forEach(button => {
        button.addEventListener('click',()=>launch(button.dataset.network,active.payload.url,active.position));
    });
    mail.addEventListener('click',()=>track('share_select','email',active.position));

    async function copyLink(button,inline) {
        const current=inline ? null : active;
        const position=inline?'article_end':current.position;
        const url=inline?publicLink(position):current.payload.url;
        const feedback=inline?inline.querySelector('.share-status'):status;
        feedback.textContent='';
        try {
            await navigator.clipboard.writeText(url);
            track('share_copy','clipboard',position);
            if (!inline && (current!==active || !sheet.open)) return;
            feedback.textContent=copy.copied;
            if (!inline) manual.hidden=true;
        } catch {
            if (inline && !sheet.open) openSheet(button,position,true);
            else if (sheet.open && current===active) showLink(url);
        }
    }
    get('.share-copy').addEventListener('click', event=>copyLink(event.currentTarget));
    native.addEventListener('click', async () => {
        const current = active;
        try {
            const request = navigator.share(current.payload);
            track('share_select', 'native',current.position);
            await request;
            if (current === active) sheet.close();
        } catch (error) {
            if (error.name !== 'AbortError' && sheet.open && current === active) showLink(current.payload.url);
        }
    });

    function bind(button) {
        button.prepend(trigger.querySelector('svg').cloneNode(true));
        button.addEventListener('click',()=>openSheet(button,button.dataset.shareSource));
        button.hidden=false;
    }
    document.querySelectorAll('[data-share-source]').forEach(bind);

    // A result can be re-rendered many times. Never read the result text or any input.
    function result(parent,position) {
        const box=document.createElement('div');
        box.className='share-result';
        const caption=document.createElement('span');
        caption.textContent=copy.together;
        const button=document.createElement('button');
        button.type='button';
        button.className='share-action';
        button.dataset.shareSource=position;
        button.textContent=document.body.dataset.pageKind==='itinerary'?copy.itinerary:copy.guide;
        button.setAttribute('aria-haspopup','dialog');
        button.setAttribute('aria-controls',sheet.id);
        bind(button);
        box.append(caption,button);
        // Keep the action next to the answer, before the longer list of follow-up links.
        parent.insertBefore(box,parent.querySelector(':scope > .links, :scope > .result-links'));
    }
    window.ChinaShare={result};

    const inline=document.querySelector('.article-share');
    if (inline) {
        const more=inline.querySelector('.share-action');
        get('.share-networks').querySelectorAll('button').forEach(original=>{
            const button=original.cloneNode(true);
            const label=original.textContent.trim();
            button.title=label;
            button.setAttribute('aria-label',label);
            button.replaceChildren(button.querySelector('span'));
            button.addEventListener('click',()=>launch(button.dataset.network,publicLink('article_end'),'article_end'));
            more.before(button);
        });
        const quickCopy=get('.share-copy').cloneNode(true);
        quickCopy.className='share-quick-copy';
        quickCopy.addEventListener('click',()=>copyLink(quickCopy,inline));
        more.before(quickCopy);
        inline.hidden=false;
    }
    trigger.hidden=false;

    // Show shortcuts only when the reader is moving back up a long page.
    const bar=document.querySelector('.travel-bar');
    if (!bar) return;
    const narrow=window.matchMedia('(max-width: 760px) and (min-height: 481px)');
    let last=window.scrollY;
    const inView=node=>{
        const bounds=node.getBoundingClientRect();
        return bounds.height>0 && bounds.top<innerHeight-72 && bounds.bottom>140;
    };
    function updateBar() {
        const y=Math.max(0,window.scrollY);
        const change=y-last;
        const field=document.activeElement;
        if (sheet.open || document.querySelector('dialog[open]')) return;
        if (!narrow.matches || y<Math.max(240,innerHeight*0.5) ||
            field?.matches('input,select,textarea,[contenteditable=true]') ||
            document.querySelector('.site-nav.open,.site-lang[open]') ||
            (inline && inView(inline)) || [...document.querySelectorAll('.share-result')].some(inView)) {
            bar.hidden=true;
        } else if (Math.abs(change)>=10) {
            bar.hidden=change>0 && !(bar.contains(field) && field.matches(':focus-visible'));
        } else return;
        last=y;
    }
    window.addEventListener('scroll',updateBar,{passive:true});
    window.addEventListener('resize',updateBar);
    window.addEventListener('pageshow',updateBar);
    document.addEventListener('focusin',updateBar);
    document.querySelector('.site-header')?.addEventListener('click',()=>requestAnimationFrame(updateBar));
    bar.querySelector('a')?.addEventListener('click',()=>{bar.hidden=true;});
})();
