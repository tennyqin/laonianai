(() => {
    'use strict';
    const el = id => document.getElementById(id);
    const dialog = el('my-plan'), catalog = el('plan-catalog')?.content;
    if (!dialog || !catalog) return;
    document.body.append(dialog);
    const lang = document.documentElement.lang === 'zh' ? 'zh' : 'en';
    const t = (en, zh) => lang === 'zh' ? zh : en;
    const key = 'cvm:trip:v1';
    const cities = new Map([...catalog.querySelectorAll('[data-city]')].map(n => [n.dataset.city,n]));
    const routes = new Map([...catalog.querySelectorAll('[data-route]')].map(n => [n.dataset.route,n]));
    const tasks = [
        ['rules', '/?lang='+lang+'#trip-start-title', 'Check passport and entry rules', '确认护照和入境要求'],
        ['ticket', '/articles/return-onward-ticket-china-visafree?lang='+lang, 'Confirm tickets and departure date', '确认客票和离境日期'],
        ['hotel', '/articles/24h-accommodation-registration-china?lang='+lang, 'Check accommodation registration', '确认住宿登记'],
        ['payments', '/articles/cash-mobile-payment-china-foreign-tourist?lang='+lang, 'Set up payments and carry cash', '准备移动支付及现金'],
        ['mobile', '/articles/mobile-internet-sim-esim-china-travel?lang='+lang, 'Set up mobile data', '安排手机上网'],
        ['rail', '/articles/public-transport-tips-china-subway-high-speed-rail?lang='+lang, 'Plan airport and rail transfers', '规划机场和高铁接驳']
    ];
    const trigger = el('open-plan'), msg = el('plan-message');
    const start = el('saved-in'), end = el('saved-out'), hotel = el('saved-hotel');
    const validDate = d => typeof d==='string' && /^\d{4}-\d\d-\d\d$/.test(d) && d<='2100-12-31'
        && Number.isFinite(Date.parse(d)) && new Date(d).toISOString().slice(0,10)===d;
    function validArticle(p) {
        return typeof p.id==='string' && /^[a-zA-Z0-9_-]{1,150}$/.test(p.id) &&
            [p.name,p.local].every(text=>typeof text==='string' && text.length<=300);
    }
    function clean(raw) {
        const items = Array.isArray(raw?.items) ? raw.items : [];
        return {
            items:items.filter(p=>p && (p.kind==='article' ? validArticle(p) : p.kind==='route' ? routes.has(p.id) :
                cities.has(p.id) && (p.kind==='city' || (p.kind==='place' && typeof p.name==='string'
                    && typeof p.local==='string' && p.name.length<=100 && p.local.length<=100)))).slice(0,150),
            start:validDate(raw?.start) ? raw.start : '', end:validDate(raw?.end) ? raw.end : '',
            hotel:typeof raw?.hotel==='string' ? raw.hotel.slice(0,140) : '',
            done:tasks.map(task=>task[0]).filter(id=>Array.isArray(raw?.done) && raw.done.includes(id))
        };
    }
    function load() {
        try { return clean(JSON.parse(localStorage.getItem(key))); }
        catch { return clean(); }
    }
    let plan = load();
    const hasPlan = p => !!(p.items.length || p.done.length || p.start || p.end || p.hotel);
    const same = (p,q) => p.kind===q.kind && p.id===q.id && (p.kind!=='place' || p.local===q.local);
    const name = p => p.kind==='place' || p.kind==='article' ? t(p.name,p.local) :
        (p.kind==='route' ? routes : cities).get(p.id).textContent;
    const track = (event,action) => window.visaTrack?.(event,{action,tool_task:'saved_trip'});
    function persist(next,action) {
        try {
            if (hasPlan(next)) localStorage.setItem(key,JSON.stringify(next));
            else localStorage.removeItem(key);
        } catch {
            if (!dialog.open) open();
            msg.textContent=t('Browser storage is unavailable. Changes were not saved.','浏览器存储不可用，更改未保存。');
            msg.scrollIntoView({block:'nearest'});
            return false;
        }
        plan=next;
        refresh();
        track(action==='clear'?'trip_clear':action==='remove'?'trip_remove':'trip_save',action);
        return true;
    }
    function node(parent,tag,label) {
        const n=document.createElement(tag);
        n.textContent=label;
        parent.append(n);
        return n;
    }
    function refresh() {
        trigger.classList.toggle('has-plan',hasPlan(plan));
        const resume=el('resume-plan');
        if (resume) {
            resume.hidden=!hasPlan(plan);
            const summary=plan.items.slice(0,3).map(name).join(' · ');
            resume.querySelector('span').textContent=[summary, [plan.start,plan.end].filter(Boolean).join(' → '),
                plan.done.length+'/'+tasks.length+t(' tasks done',' 项已完成')].filter(Boolean).join(' · ');
        }
        document.querySelectorAll('button[data-save]').forEach(paint);
        document.querySelectorAll('[data-use-dates]').forEach(n=>n.hidden=!plan.start);
        if (dialog.open) renderItems();
    }
    function renderItems() {
        const list=el('plan-items');
        list.replaceChildren();
        if (!plan.items.length) node(list,'p',t('Save a guide, city, sight or itinerary to find it here.','收藏的攻略、城市、景点和路线会显示在这里。'));
        for (const p of plan.items) {
            const row=node(list,'div','');
            const a=node(row,'a',name(p));
            const anchor=Number.isInteger(p.stop) && p.stop>0 ? '#sight-'+p.stop : '#trip';
            a.href=(p.kind==='article'?'/articles/':p.kind==='route'?'/routes/':'/city/')+p.id+'?lang='+lang+(p.kind==='place'?anchor:'');
            a.dataset.action='trip_resume';
            if (p.kind==='place') node(a,'small',cities.get(p.id).textContent+' · '+t(p.local,p.name));
            const remove=node(row,'button','×');
            remove.setAttribute('aria-label',t('Remove ','移除')+name(p));
            remove.onclick=()=>{
                const current=load();
                if (persist({...current,items:current.items.filter(i=>!same(i,p))},'remove'))
                    (list.querySelector('button') || el('close-plan')).focus({preventScroll:true});
            };
        }
        el('clear-plan').hidden=!hasPlan(plan);
        el('plan-tasks').querySelectorAll('input').forEach(c=>c.checked=plan.done.includes(c.value));
    }
    function fillForm() {
        start.value=plan.start;
        end.value=plan.end;
        hotel.value=plan.hotel;
        end.setCustomValidity('');
        start.setCustomValidity('');
    }
    function open() {
        document.querySelector('.site-nav-toggle[aria-expanded="true"]')?.click();
        document.querySelectorAll('.site-header details[open]').forEach(n=>n.open=false);
        plan=load();
        msg.textContent='';
        fillForm();
        if (!dialog.open) dialog.showModal();
        dialog.scrollTop=0;
        refresh();
        track('trip_open',hasPlan(plan)?'resume':'new');
    }
    for (const [id,href,en,zh] of tasks) {
        const row=node(el('plan-tasks'),'div','');
        const box=node(row,'input','');
        box.type='checkbox';
        box.value=id;
        box.setAttribute('aria-label',t(en,zh));
        const a=node(row,'a',t(en,zh));
        a.href=href;
        a.dataset.action='trip_task_open';
        box.onchange=()=>{
            const current=load(), done=new Set(current.done);
            if (box.checked) done.add(id); else done.delete(id);
            if (!persist({...current,done:[...done]},box.checked?'task_done':'task_undo')) box.checked=!box.checked;
        };
    }
    el('plan-notes').oninput=()=>{start.setCustomValidity('');end.setCustomValidity('');};
    el('plan-notes').onsubmit=e=>{
        e.preventDefault();
        for (const input of [start,end]) {
            if (input.value && !validDate(input.value)) {
                input.setCustomValidity(t('Enter a valid date (YYYY-MM-DD).','请输入有效日期 YYYY-MM-DD。'));
                return input.reportValidity();
            }
        }
        if (start.value && end.value && end.value<start.value) {
            end.setCustomValidity(t('Departure cannot be before arrival.','离境不能早于入境。'));
            return end.reportValidity();
        }
        if (persist({...load(),start:start.value,end:end.value,hotel:hotel.value.trim()},'notes')) {
            msg.textContent=t('Dates and hotel updated on this device.','已在本机更新日期和酒店。');
            msg.scrollIntoView({block:'nearest'});
        }
    };
    el('clear-plan').onclick=()=>{
        if (!window.confirm(t('Remove this trip, dates, hotel and checklist from this browser?','从此浏览器删除行程、日期、酒店及清单？'))) return;
        if (persist(clean(),'clear')) {
            fillForm();
            window.ChinaTrip?.clearTransfer();
            msg.textContent=t('Trip cleared.','已清空行程。');
            el('close-plan').focus();
        }
    };
    function item(btn) {
        const p={kind:btn.dataset.save,id:btn.dataset.id};
        if (p.kind==='article') Object.assign(p,{name:btn.dataset.name,local:btn.dataset.local});
        if (p.kind==='place') Object.assign(p,{name:btn.dataset.name,local:btn.dataset.local,stop:Number(btn.dataset.stop)});
        return p;
    }
    const barSave=document.querySelector('.travel-save');
    const pageSave=document.querySelector('.guide-actions [data-save],.article-share [data-save]');
    function paint(btn) {
        const p=item(btn), saved=plan.items.some(i=>same(i,p));
        btn.setAttribute('aria-pressed',String(saved));
        btn.textContent=saved?t('✓ Saved','✓ 已收藏'):p.kind==='city'?t('+ Save city','＋ 收藏城市'):
            p.kind==='route'?t('+ Save route','＋ 收藏路线'):p.kind==='article'?t('+ Save guide','＋ 收藏攻略'):t('+ Save','＋ 收藏');
        btn.setAttribute('aria-label',(saved?t('Remove ','取消收藏'):t('Save ','收藏'))+name(p));
        if (barSave && pageSave===btn) {
            barSave.setAttribute('aria-pressed',String(saved));
            barSave.querySelector('span').textContent=saved?t('Saved','已收藏'):t('Save','收藏');
        }
    }
    function bind(btn) {
        btn.hidden=false;
        paint(btn);
        btn.onclick=()=>{
            const p=item(btn), current=load(), saved=current.items.some(i=>same(i,p));
            const items=saved?current.items.filter(i=>!same(i,p)):[...current.items,p];
            persist({...current,items},saved?'remove':p.kind);
        };
    }
    function saveTrip(parent,ids,arrival,departure) {
        const stops=[...new Set(ids.filter(id=>cities.has(id)))];
        const dated=validDate(arrival) && (!departure || (validDate(departure) && departure>=arrival));
        if (!stops.length && !dated) return;
        const label=dated && stops.length ? t('Save dates & stops','保存日期和城市') :
            dated?t('Save trip dates','保存行程日期'):t('Save stops','收藏停留城市');
        const compact=parent.classList.contains('share-result');
        const btn=node(parent,'button',compact?t('Save trip','保存行程'):label);
        if (compact) btn.title=label;
        btn.type='button';
        btn.className='plan-primary';
        btn.onclick=()=>{
            const current=load();
            if (dated && ((current.start && current.start!==arrival)||(current.end && current.end!==departure))
                    && !window.confirm(t('Replace your saved dates with these trip dates?','要用本次行程日期替换已保存的日期吗？'))) return;
            for (const id of stops) if (!current.items.some(p=>p.kind==='city'&&p.id===id)) current.items.push({kind:'city',id});
            if (dated) Object.assign(current,{start:arrival,end:departure||''});
            if (persist(current,'itinerary')) open();
        };
    }
    if (typeof dialog.showModal!=='function') return;
    if (barSave && pageSave) {
        barSave.hidden=false;
        barSave.onclick=()=>pageSave.click();
    }
    const barPlan=document.querySelector('button.travel-start');
    if (barPlan) {
        barPlan.hidden=false;
        barPlan.onclick=()=>{track('mobile_plan_open','checklist');open();};
    }
    trigger.hidden=false;
    trigger.onclick=open;
    el('close-plan').onclick=()=>dialog.close();
    dialog.addEventListener('click',event=>{
        // A same-page jump (e.g. Recheck entry from home) does not reload the document.
        if (event.target===dialog || event.target.closest('a[href]')) dialog.close();
    });
    if (el('resume-plan')) el('resume-plan').querySelector('button').onclick=open;
    window.addEventListener('pageshow',()=>{plan=load();refresh();});
    window.addEventListener('storage',event=>{
        if (event.key===key || event.key===null) {plan=load();refresh();if (dialog.open) fillForm();}
    });
    window.ChinaPlan={cities,routes,saveTrip,open,dates:()=>({entryDate:plan.start,departureDate:plan.end})};
    document.querySelectorAll('button[data-save]').forEach(bind);
    refresh();
})();
