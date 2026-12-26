(() => {
    'use strict';
    const lang = document.documentElement.lang==='zh' ? 'zh' : 'en';
    const t = (en,zh) => lang==='zh'?zh:en;
    const key='cvm:continue:v1';
    const fields=['entryDate','departureDate','origin','destination','entryPort','exitPort'];
    function clearTransfer() {
        try { sessionStorage.removeItem(key); } catch { /* Optional on restricted browsers. */ }
    }
    // Carry only the fields needed by an explicit, same-tab next step. Never persist declarations.
    function forward(anchor,values) {
        anchor.addEventListener('click',event=>{
            if (event.defaultPrevented || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || event.button) return;
            const target=new URL(anchor.href);
            if (target.origin!==location.origin) return;
            const data={};
            for (const field of fields) if (values[field]) data[field]=values[field];
            if (target.pathname+target.search===location.pathname+location.search) {
                window.dispatchEvent(new CustomEvent('trip-continue',{detail:{hash:target.hash,data}}));
                return;
            }
            try {
                sessionStorage.setItem(key,JSON.stringify({data,to:target.href,expires:Date.now()+900000}));
            } catch { /* The linked tool still works without storage. */ }
        });
    }
    function receive() {
        try {
            const item=JSON.parse(sessionStorage.getItem(key));
            clearTransfer();
            if (item?.to===location.href && item.expires>Date.now() && item.data) return item.data;
        } catch { clearTransfer(); }
        return {};
    }
    const incoming=receive();
    function applyDates(parent,apply,before) {
        const button=document.createElement('button');
        button.type='button';
        button.className='plan-secondary';
        button.dataset.useDates='';
        button.hidden=!window.ChinaPlan?.dates().entryDate;
        button.textContent=t('Use saved dates','使用已保存日期');
        button.onclick=()=>apply(window.ChinaPlan.dates());
        parent.insertBefore(button,before || parent.firstChild);
    }
    function step(parent,href,title,action,values) {
        const link=document.createElement('a');
        link.href=href;
        link.dataset.action=action;
        link.textContent=title;
        if (values) forward(link,values);
        parent.append(link);
        return link;
    }
    function next(parent,{code,route,city,stops=[],data={},status}) {
        const plan=window.ChinaPlan;
        if (!plan || !['eligible','calculated','estimate','basic','pending'].includes(status)) return;
        const {cities,routes}=plan;
        const box=document.createElement('div');
        box.className='plan-next';
        const title=document.createElement('strong');
        const transit=route==='transit240', island=route==='hainan', short=route==='transit24';
        const dates={...data,entryDate:data.entryDate || data.transitArrival?.slice(0,10),
                     departureDate:data.departureDate || data.transitDeparture?.slice(0,10)};
        const days=dates.departureDate ? (Date.parse(dates.departureDate)-Date.parse(dates.entryDate))/86400000 : Number(data.days);
        const restricted=status==='pending'||transit||island||short;
        title.textContent=restricted ? t('What to verify next','接下来需要核对') : t('Plan your visit','接着规划行程');
        box.append(title);
        const links=document.createElement('div');
        links.className='plan-links';
        box.append(links);
        const query='?lang='+lang+(code && code!=='other'&&!short?'&country='+encodeURIComponent(code):'');
        const known=[...new Set([city,...stops])].filter(id=>cities.has(id) && (!island || cities.get(id).dataset.island==='true'));
        if (short) {
            step(links,'/articles/leave-airport-china-24-hour-transit?lang='+lang,t('Can I leave the airport?','能否离开机场？'),'next_step_click');
        } else if (transit || (status==='pending' && !island)) {
            if (transit && known.length) {
                step(links,'/city/'+known[0]+query+'#city-trip-panel',t('Check all my stops','核对全部停留地'),'result_route_open',dates).dataset.city=known[0];
            } else {
                step(links,'/cities'+query+'#visa-map',t('Check entry options by city','按城市核对入境条件'),'result_city_open');
            }
        }
        const suggestions=known.length?known:island?['haikou','sanya']:restricted?[]:['shanghai','beijing','chengdu'];
        for (const id of suggestions.slice(0,3)) {
            const place=cities.get(id);
            const label=place.textContent+(restricted?t(' entry & transport','入境与交通'):'');
            const a=step(links,'/city/'+id+query+(restricted?'#entry':'#time-plan'),label,'result_city_open',dates);
            a.dataset.city=id;
        }
        if (!restricted && Number.isFinite(days) && days>=4) {
            const candidates=[...routes.values()].filter(r=>Number.parseInt(r.dataset.days,10)<=days
                && (!known.length || r.dataset.stops.split(',').includes(known[0])));
            const best=candidates.sort((a,b)=>parseInt(b.dataset.days,10)-parseInt(a.dataset.days,10))[0];
            if (best) {
                const a=step(links,'/routes/'+best.dataset.route+query,best.dataset.days+t(' days · ','天 · ')+best.textContent,'result_route_open',dates);
                a.dataset.route=best.dataset.route;
            }
        }
        if (!restricted) step(links,'/articles/public-transport-tips-china-subway-high-speed-rail?lang='+lang,
            t('Trains & metro','高铁与地铁'),'next_step_click');
        plan.saveTrip(parent.querySelector('.share-result') || box,known,dates.entryDate,dates.departureDate);
        const tasks=document.createElement('button');
        tasks.type='button';
        tasks.className='plan-secondary';
        tasks.textContent=t('Arrival checklist','出发清单');
        tasks.onclick=plan.open;
        box.append(tasks);
        parent.append(box);
    }
    window.ChinaTrip={incoming,forward,clearTransfer,next,applyDates};
})();
