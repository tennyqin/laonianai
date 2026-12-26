(() => {
    const zh = document.documentElement.lang === 'zh';
    const search = document.getElementById('city-search');
    const panel = document.getElementById('city-trip-panel');
    if (panel) {
        const reveal = () => {
            if (['#city-trip-panel','#city-trip'].includes(location.hash)) panel.open = true;
        };
        document.querySelectorAll('[href="#city-trip-panel"]').forEach(link => link.addEventListener('click', () => {
            panel.open = true;
        }));
        window.addEventListener('hashchange', reveal);
        reveal();
    }
    const planner = document.getElementById('time-plan');
    if (planner) {
        const bar=planner.querySelector('.time-choices');
        const cost=planner.querySelector('.time-cost');
        const range=cost.dataset.budget.split('–').map(Number);
        const budget=planner.querySelector('.time-budget');
        const updateTime=()=>{
            const duration=bar.querySelector('[aria-pressed="true"]').dataset.duration;
            const values=[...budget.querySelectorAll('input')];
            const output=budget.querySelector('output');
            output.textContent='';
            if (!duration.endsWith('h') || values.some(input=>!input.validity.valid)) return;
            const left=parseInt(duration,10)*60-values.reduce((sum,i)=>sum+Number(i.value),0);
            output.textContent=left<=0 ? (zh?'没有游览余量，请留在机场。':'No sightseeing time left. Stay at the airport.')
                : zh?'预计剩余 '+left+' 分钟，仍须取得入境许可。':'About '+left+' minutes left. You still need permission to enter.';
        };
        budget.hidden=false;
        budget.addEventListener('input',updateTime);
        const show = duration => {
            bar.querySelectorAll('button').forEach(b=>b.setAttribute('aria-pressed', String(b.dataset.duration===duration)));
            planner.querySelectorAll('[data-for]').forEach(n=>n.hidden=!n.dataset.for.split(' ').includes(duration));
            updateTime();
            const days=duration.endsWith('d')?parseInt(duration,10):0;
            cost.hidden=!days;
            if (days) cost.textContent=(zh?days+'天人均餐饮与市内交通约 ¥':'Food & local rides for '+days+(days===1?' day':' days')+' · ¥')
                +range.map(v=>v*days).join('–')+(zh?'，不含住宿、门票和城际交通。':' CNY per person. Hotels, tickets and intercity travel extra.');
        };
        bar.addEventListener('click',event=>{
            const duration=event.target.dataset.duration;
            if (!duration) return;
            show(duration);
            window.visaTrack?.('city_duration_select',{action:duration});
        });
        bar.hidden=false;
        const data=window.ChinaTrip?.incoming;
        const days=(Date.parse(data?.departureDate)-Date.parse(data?.entryDate))/86400000;
        show(days>=5?'5d':days>=3?'3d':'1d');
        if (location.hash==='#time-plan') planner.scrollIntoView({block:'start'});
    }
    const zoom = document.getElementById('map-size');
    if (zoom) {
        const map = document.getElementById('map-canvas');
        zoom.hidden = false;
        zoom.addEventListener('click', () => {
            const expanded = map.classList.toggle('expanded');
            zoom.setAttribute('aria-expanded', String(expanded));
            zoom.textContent = expanded ? (zh ? '还原地图' : 'Fit map to screen') : (zh ? '放大地图' : 'Enlarge map');
            if (expanded) map.scrollLeft = (map.scrollWidth - map.clientWidth) / 2;
        });
    }
    if (search) {
        const simplify = value => value.toLowerCase().replace(/[\s’'·-]/g, '');
        const cards = Array.from(document.querySelectorAll('#city-deck .city-card'));
        const filters = document.querySelector('.city-filters');
        const buttons = filters.querySelectorAll('button');
        let interest = '';
        const filter = () => {
            const query = simplify(search.value);
            buttons.forEach(button => button.setAttribute('aria-pressed', String(interest === button.dataset.interest)));
            // City names take priority over incidental substring matches (Xi'an / Xiang River).
            const exact = query && cards.find(card => card.dataset.city === query || card.dataset.local === query);
            let count = 0;
            cards.forEach(card => {
                const matches = !interest || card.dataset.interests.split(' ').includes(interest);
                card.hidden = !matches || (exact ? card !== exact : !simplify(card.dataset.search).includes(query));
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
