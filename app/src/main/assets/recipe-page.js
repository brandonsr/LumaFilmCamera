(function () {
  // Read only the visible recipe the user selected. No bridge, catalogue API or remote code.
  function visible(el) {
    return el && el.getClientRects().length > 0 && getComputedStyle(el).visibility !== 'hidden';
  }
  const detail = document.querySelector('#detail');
  const root = visible(detail) ? detail :
      document.querySelector('article .entry-content') || document.querySelector('article') ||
      document.querySelector('main') || document.body;
  const blocked = /checking your browser|confirm you are human|verify you are human|just a moment/i
      .test(document.title + '\n' + (root.innerText || '').slice(0, 1000));
  if (blocked) return JSON.stringify({blocked:true, url:location.href});
  function text(node) {
    if (node.nodeType === 3) return node.nodeValue;
    if (node.nodeType !== 1 || /^(SCRIPT|STYLE|NOSCRIPT|NAV|FORM)$/.test(node.tagName)) return '';
    if (node.tagName === 'BR') return '\n';
    const block = /^(P|DIV|LI|TR|TD|TH|DT|DD|H[1-6]|SECTION|FIGCAPTION)$/.test(node.tagName);
    return (block ? '\n' : '') + Array.from(node.childNodes).map(text).join('') + (block ? '\n' : '');
  }
  let rows = [];
  root.querySelectorAll('.setting-row').forEach(row => {
    const k=row.querySelector('.k'), v=row.querySelector('.v');
    if (k && v) rows.push(k.textContent.trim() + ': ' + v.textContent.trim());
  });
  root.querySelectorAll('tr').forEach(row => {
    const cells=row.querySelectorAll('th,td');
    if (cells.length === 2) rows.push(cells[0].textContent.trim() + ': ' + cells[1].textContent.trim());
  });
  root.querySelectorAll('dt').forEach(key => {
    const value=key.nextElementSibling;
    if (value && value.tagName === 'DD') rows.push(key.textContent.trim() + ': ' + value.textContent.trim());
  });
  const heading = visible(detail) ? detail.querySelector('h2,h1') : (document.querySelector('.entry-title') || document.querySelector('article h1') || document.querySelector('main h1') || document.querySelector('h1'));
  const image = visible(detail) ? detail.querySelector('#detail-main-img') : null;
  const og = document.querySelector('meta[property="og:image"]');
  return JSON.stringify({title:heading ? heading.textContent.trim() : document.title,
    text:rows.join('\n') + '\n' + text(root).slice(0,80000),
    image:image ? image.src : og ? og.content : '', url:location.href});
})()
