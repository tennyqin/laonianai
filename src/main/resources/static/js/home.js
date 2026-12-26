(() => {
    // Keep old deep links and the browser's back/forward navigation useful.
    function revealPolicy() {
        const target = document.getElementById(location.hash.slice(1));
        if (!target || !target.matches('details.policy-list')) return;
        target.open = true;
        target.scrollIntoView({block: 'start'});
    }
    document.addEventListener('click', event => {
        const link = event.target.closest('a[href]');
        if (link && link.hash && link.href === location.href) revealPolicy();
    });
    window.addEventListener('hashchange', revealPolicy);
    revealPolicy();
})();

(() => {
    const filters=document.querySelector('.length-filters');
    if (!filters) return;
    filters.hidden=false;
    filters.addEventListener('click',event=>{
        const length=event.target.dataset.length;
        if (!length) return;
        for (const button of filters.querySelectorAll('button')) {
            button.setAttribute('aria-pressed',String(button.dataset.length===length));
        }
        for (const link of document.querySelectorAll('.trip-list a[data-range]')) {
            const [min,max]=link.dataset.range.split('–').map(Number);
            link.hidden=length!=='0' && (+length<min || +length>max);
        }
        window.visaTrack?.('route_length_select',{action:length==='0'?'all':length+'d'});
    });
})();
