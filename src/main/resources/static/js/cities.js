(() => {
    const zh = document.documentElement.lang === 'zh';
    const search = document.getElementById('city-search');
    if (search) {
        const simplify = value => value.toLowerCase().replace(/[\s’'·-]/g, '');
        const cards = Array.from(document.querySelectorAll('#city-deck .city-card'));
        const filters = document.querySelector('.city-filters');
        const buttons = filters.querySelectorAll('button');
        let interest = '';
        const filter = () => {
            const query = simplify(search.value);
            buttons.forEach(button => button.setAttribute('aria-pressed', String(interest === button.dataset.interest)));
            let count = 0;
            cards.forEach(card => {
                const matches = !interest || card.dataset.interests.split(' ').includes(interest);
                card.hidden = !matches || !simplify(card.dataset.search).includes(query);
                if (!card.hidden) count++;
            });
            document.getElementById('city-count').textContent = count + (zh ? ' 座城市' : count === 1 ? ' city' : ' cities');
            document.getElementById('no-cities').hidden = count !== 0;
        };
        search.parentElement.hidden = false;
        filters.hidden = false;
        buttons.forEach(button => button.addEventListener('click', () => {
            interest = button.dataset.interest;
            window.visaTrack?.('city_filter',{action:interest || 'all'});
            filter();
        }));
        document.getElementById('city-reset').addEventListener('click', () => {
            interest = '';
            search.value = '';
            filter();
            search.focus();
        });
        search.addEventListener('input', filter);
        search.addEventListener('change', () => {
            if (search.value.trim()) window.visaTrack?.('city_search');
        });
        filter();
    }
    if (navigator.clipboard && navigator.clipboard.writeText) {
        document.querySelectorAll('.copy-place').forEach(button => {
            button.hidden = false;
            const label = button.textContent;
            button.setAttribute('aria-live', 'polite');
            button.addEventListener('click', async () => {
                try {
                    await navigator.clipboard.writeText(button.dataset.place);
                    button.textContent = zh ? '已复制' : 'Copied';
                    window.visaTrack?.(button.dataset.phrase ? 'city_copy_phrase' : 'city_copy_place');
                } catch {
                    button.textContent = zh ? '请选择中文手动复制' : 'Select the Chinese text to copy';
                }
                setTimeout(() => { button.textContent = label; }, 2600);
            });
        });
    }
})();
