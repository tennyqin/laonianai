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
