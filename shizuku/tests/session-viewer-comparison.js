// Run in the offline viewer's browser console or evaluate as a WebView test script.
// Uses the public file picker and controls with synthetic CSVs, including the original eight columns.
(async () => {
  const log = [];
  const $ = id => document.getElementById(id);
  const expect = (condition, message) => { if (!condition) throw new Error(message); };
  const pause = () => new Promise(resolve => setTimeout(resolve, 15));
  const base = Date.UTC(2026, 1, 10, 6);
  const headers = ['unix_millis', 'sampling_segment', 'battery_percent', 'temperature_deci_c',
    'battery_mV', 'battery_current_uA', 'android_plugged', 'android_status',
    'remaining_charge_uAh', 'android_interactive'];
  const observed = (t, segment, pct, temp, mv, ua, plug, status, screen) =>
      [base + t * 60000, segment, pct, temp, mv, ua, plug, status, '', screen];
  const sessionOne = [
    observed(0, 3, 40, 292, 4000, 100000, 1, 2, 1),
    observed(1, 3, 41, 296, 4000, 300000, 1, 2, 1),
    observed(3, 3, 43, '', 4000, 600000, 1, 2, 1),
    observed(4, 3, 44, 320, 4000, '', 1, 2, 1),
    observed(5, 3, 45, 302, '', 900000, 1, 2, 1),
    observed(6, 3, 46, 301, 4000, 700000, 1, 2, 1),
  ];
  const sessionTwo = Array.from({length: 8}, (_, i) =>
      observed(10 + i, 3, 80 - i, 270, 4200, -200000, 0, 3, 0));
  const missing = observed(40, 4, '', -2147483648, 0, -2147483648, 2, 4, '');
  async function upload(groups, columns) {
    const records = [headers.slice(0, columns), ...groups.flat().map(row => row.slice(0, columns))];
    const files = new DataTransfer();
    files.items.add(new File(['\uFEFF'+records.map(fields => fields.join(',')).join('\r\n')],
        'same-device.csv', {type: 'text/csv'}));
    $('file').files = files.files;
    $('file').dispatchEvent(new Event('change'));
    for (let i = 0; i < 200 && $('status').textContent.startsWith('正在'); i++) await pause();
    expect(!$('report').hidden, 'CSV import');
  }
  function choose(id, value) {
    $(id).value = String(value);
    $(id).dispatchEvent(new Event('change'));
  }
  function pair(name) {
    const row = Array.from($('compareRows').rows).find(r => r.cells[0].textContent === name);
    expect(row, 'missing comparison row '+name);
    return [row.cells[1].textContent, row.cells[2].textContent];
  }
  try {
    if (innerWidth === 360) document.documentElement.style.fontSize = '200%';
    for (let round = 1; round <= 5; round++) {
      $('comparison').open = false;
      const charge=sessionOne.map(row => row.map((value, index) => index===2 ? value+round-1 : value));
      await upload([charge, sessionTwo, [missing]], 10);
      choose('session', 0);
      $('comparison').querySelector('summary').click();
      for (let i = 0; i < 30 && !$('compareRows').rows.length; i++) await pause();
      choose('comparePeer', 1);
      expect($('compareA').textContent.includes('#1') && $('compareB').textContent.includes('#2'), 'distinct IDs');
      expect($('compareNotice').textContent.includes('状态不同'), 'incomparable conditions');
      expect(pair('电源与系统状态').join(' / ').includes('适配器 · 正在充电 / 使用电池 · 正在放电'), 'sources');
      expect(pair('起止时间')[0] !== pair('起止时间')[1], 'actual time ranges');
      expect(pair('观测时长')[0].includes('6 分钟（6 个样本）'), 'covered elapsed time');
      expect(pair('电量范围').join(' / ').includes((39+round)+'%–'+(45+round)+'%（6/6 个样本） / 73%–80%'), 'range');
      expect(pair('峰值电池温度')[0].includes('32.0 °C（5/6 个样本）'), 'peak and missing temperature');
      // (200×1 + 450×2 + 800×1) / 4 = 475; power only covers the first three minutes.
      expect(pair('平均电池端净电流')[0] === '+475.0 mA（覆盖 4 分钟）', 'weighted signed current and missing gap');
      expect(pair('平均电池端净功率')[0] === '+1.47 W（覆盖 3 分钟）', 'average of paired power samples');
      expect(pair('平均电池端净功率')[1] === '-0.84 W（覆盖 7 分钟）', 'signed discharge power');
      expect(pair('平均电量净变化')[0].includes('+60.0') && pair('平均电量净变化')[1].includes('-60.0'), 'net percentage rates');
      expect(pair('可交互期间')[0].includes('+60.0') && pair('不可交互期间')[1].includes('-60.0'), 'screen groups');
      choose('comparePeer', 2);
      expect(pair('电量范围')[1] === '没有电量读数' && pair('峰值电池温度')[1] === '没有温度读数', 'absent fields');
      expect(pair('平均电池端净功率')[1] === '无连续有效读数', 'isolated sample');
      choose('session', 2);
      expect($('compareA').textContent !== $('compareB').textContent && $('comparePeer').value !== '2', 'auto-select distinct peer');
      choose('filter', 2);
      expect($('session').options.length === 1 && $('comparePeer').options.length === 3, 'peer can use another filtered status');
      expect(document.documentElement.scrollWidth <= window.innerWidth + 1, 'no viewport overflow');
      await upload([sessionTwo, sessionOne], 8);
      choose('session', 0); choose('comparePeer', 1);
      expect(pair('可交互期间').every(v => v.includes('0 对样本')), 'legacy unknown screen');
      expect(pair('平均电池端净电流')[1].includes('+475.0'), 'legacy core channels');
      await upload([sessionOne, sessionTwo], 8);
      choose('session', 0); choose('comparePeer', 1);
      expect(pair('电源与系统状态')[0].includes('适配器') && $('comparePeer').selectedOptions[0].text.includes('使用电池'), 'same-length replacement resets both lists');
      await upload([sessionOne], 8);
      expect($('compareControls').hidden && $('compareNotice').textContent.includes('只有一段'), 'single session');
      log.push('PASS round '+round+' · selected files, IDs, elapsed time, missing pairs, weighted current/power, sign, confidence, old CSV, filter and 1-session guard. width='+innerWidth);
    }
    window.checkResult=log.join('\n')+'\nALL FIVE PASSED';
  } catch (e) {window.checkResult=log.join('\n')+'\nFAIL '+e.message+'\n'+e.stack;}
  console.log(window.checkResult);
})();void 0
