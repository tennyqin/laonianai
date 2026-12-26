(() => {
    const box = document.getElementById('port-search');
    const field = document.getElementById('port-filter');
    const zh = document.documentElement.lang === 'zh';
    const normalize = value => value.toLowerCase().replace(/[\s'’.-]/g, '');
    const rows = [...document.querySelectorAll('#regions tr')].map(row => ({
        row,
        names: [...row.querySelectorAll('[data-names]')].flatMap(a => a.dataset.names.split(' ').map(normalize)),
        text: normalize(row.dataset.keywords),
        ports: [...row.querySelectorAll('li')]
    }));
    function filter() {
        const query = normalize(field.value);
        const code = query.length === 3 && rows.some(r => r.ports.some(li => li.textContent.startsWith(query.toUpperCase()+' · ')));
        const city = query && rows.find(r => r.names.includes(query));
        let matches = 0;
        for (const {row,text,ports,names} of rows) {
            let found = !code && (text.includes(query) || names.some(name => name.includes(query)));
            for (const li of ports) {
                const match = !!query && (code ? li.textContent.startsWith(query.toUpperCase()+' · ') : normalize(li.textContent).includes(query));
                li.classList.toggle('port-match',match);
                found ||= match;
            }
            if (city) found = city.row === row;
            row.hidden = !found;
            if (found) matches++;
        }
        document.querySelector('.ports-page .table-wrap').hidden = !matches;
        document.getElementById('region-count').textContent = matches ?
            (zh ? '匹配 '+matches+' 个省级地区。请分别核对入境口岸和停留区域。' :
                matches+(matches === 1 ? ' region' : ' regions')+' · Check both your entry port and permitted area.') :
            (zh ? '未匹配。请尝试省名或查官方名单，不能据此判断是否可入境。' :
                'No matching region. Try a province or check the official list below.');
    }
    field.addEventListener('input',filter);
    box.querySelector('button').addEventListener('click',()=>{field.value='';filter();field.focus();});
    filter();
    box.hidden=false;
})();
