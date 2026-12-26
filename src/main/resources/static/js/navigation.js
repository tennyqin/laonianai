(() => {
    const header = document.querySelector('.site-header');
    if (!header) return;
    const btn = header.querySelector('.site-nav-toggle');
    const nav = header.querySelector('.site-nav');
    const label = btn.querySelector('.sr-only');
    const openText = label.textContent;
    const closeText = document.documentElement.lang === 'zh' ? '收起菜单' : 'Close menu';
    const groups = [...header.querySelectorAll('details')];
    const language = header.querySelector('.site-lang');

    // Keep public route choices on language changes. Never carry form dates or travel history in URLs.
    const here = new URL(location.href);
    const languageLinks = [...language.querySelectorAll('a')];
    const initialTargets = languageLinks.map(link => link.href);
    function updateLanguageLinks() {
        languageLinks.forEach((link,index) => {
            const next = new URL(initialTargets[index]);
            if (here.pathname==='/' || here.pathname==='/articles') {
                ['keyword','category','page','city','size'].forEach(function(key){
                    if(here.searchParams.has(key))next.searchParams.set(key,here.searchParams.get(key));
                });
            }
            if(document.body.dataset.pageKind==='country'){
                ['entryMode','purpose','city'].forEach(function(key){
                    const value = here.searchParams.get(key);
                    if(value && /^[a-z0-9-]{1,50}$/.test(value))next.searchParams.set(key,value);
                });
            }
            if (['#entry','#time-plan','#trip','#local','#city-search-heading','#city-trip','#city-trip-panel','#visa-map','#routes','#prepare','#experience',
                '#eligibility-checker','#stay-calculator','#article-trip-tool','#unilateral','#mutual','#transit','#hainan',
                '#visa-application','#visa-faq','#comparison','#group-visa-free','#trip-start-title','#policies','#city-feature-title','#questions','#featured-countries-title','#travel-tips'].includes(location.hash))next.hash=location.hash;
            link.href=next.pathname+next.search+next.hash;
        });
    }
    updateLanguageLinks();
    window.addEventListener('hashchange', updateLanguageLinks);

    function setMenu(open) {
        nav.classList.toggle('open', open);
        btn.setAttribute('aria-expanded', String(open));
        label.textContent = open ? closeText : openText;
        if (!open) nav.querySelectorAll('details').forEach(group => group.open = false);
    }
    function closeAll() {
        language.open = false;
        setMenu(false);
    }
    btn.addEventListener('click', () => {
        language.open = false;
        setMenu(!nav.classList.contains('open'));
    });
    for (const group of groups) {
        group.addEventListener('toggle', () => {
            if (!group.open) return;
            groups.forEach(item => { if (item !== group) item.open = false; });
            if (group === language) setMenu(false);
        });
    }
    document.addEventListener('keydown', event => {
        if (event.key !== 'Escape') return;
        const current = groups.find(group => group.open);
        if (current) {
            current.open = false;
            current.querySelector('summary').focus();
        } else if (nav.classList.contains('open')) {
            setMenu(false);
            btn.focus();
        }
    });
    document.addEventListener('click', event => {
        if (!header.contains(event.target) || event.target.closest('a')) closeAll();
        else groups.forEach(group => { if (!group.contains(event.target)) group.open = false; });
    });
    document.addEventListener('focusin', event => {
        if (!header.contains(event.target)) closeAll();
        else groups.forEach(group => { if (!group.contains(event.target)) group.open = false; });
    });
    window.matchMedia('(max-width: 1000px)').addEventListener('change', closeAll);
})();
