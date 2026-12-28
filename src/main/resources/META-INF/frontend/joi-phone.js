// The tables on a phone. In a window narrower than 768 pixels a table of columns does not fit, so the stylesheet (joi-styles.css, "a table on a
// phone") shows each row as a card: its title, then the other columns as "label: value", then its buttons. This script tells the stylesheet
// which cell is what, for every vaadin-grid of the page:
//   ::part(phone-title)   the first column with a header, or the one whose header the grid's attribute "phone-title" names
//   ::part(phone-select)  a column with no header before the title: the check box of the row, or its mark
//   ::part(phone-tools)   a column with no header after it: the buttons of the row
//   ::part(phone-value)   any other; the content of the cell has its header in data-label
// In a wider window the marks change nothing.

const PARTS = ['phone-select', 'phone-title', 'phone-tools', 'phone-value'];
const watched = new WeakSet();

function content(cell) {
  const slot = cell.querySelector('slot');
  return slot ? slot.assignedElements()[0] : null;
}

function mark(grid) {
  const root = grid.shadowRoot;
  const header = root && root.querySelector('#header');
  if (!header) {
    return;
  }
  // the invisible element with the widths of the columns, for which a table of cards would scroll sideways
  const sizer = root.querySelector('#sizer');
  if (sizer) {
    sizer.part.add('phone-sizer');
  }
  // the cells of a row stand in the order of the columns, in the header too; a header of several rows has the columns' own names in its last one
  const names = header.lastElementChild ? [...header.lastElementChild.children] : [];
  const text = names.map(cell => (content(cell) ? content(cell).textContent.trim() : ''));
  const wanted = grid.getAttribute('phone-title');
  const kinds = [];
  for (const row of root.querySelectorAll('#items > tr')) {
    const cells = [...row.children].filter(cell => !cell.part.contains('details-cell'));
    if (!cells.some(cell => content(cell) && content(cell).childNodes.length)) {
      continue;
    }
    const named = wanted ? text.indexOf(wanted) : -1;
    const title = named >= 0 ? named : Math.max(0, text.findIndex(label => label));
    cells.forEach((cell, index) => {
      const label = text[index] || '';
      const kind = !label && index < title ? 'phone-select' : index === title ? 'phone-title' : label ? 'phone-value' : 'phone-tools';
      set(cell, kind);
      kinds[index] = kind;
      const shown = content(cell);
      if (shown && shown.dataset.label !== label) {
        shown.dataset.label = label;
      }
      if (shown) {
        shown.classList.toggle('phone-title', kind === 'phone-title');
      }
    });
  }
  // only the box that selects all is shown of the header, where there is one (a table that loads as it is scrolled hides it)
  names.forEach((cell, index) => {
    const box = kinds[index] === 'phone-select' && content(cell) && content(cell).querySelector('vaadin-checkbox');
    set(cell, box && box.style.visibility !== 'hidden' ? 'phone-select' : null);
  });
}

function set(cell, kind) {
  for (const part of PARTS) {
    if (cell.part.contains(part) !== (part === kind)) {
      cell.part.toggle(part, part === kind);
    }
  }
}

function watch(grid) {
  if (watched.has(grid)) {
    return;
  }
  watched.add(grid);
  let pending = false;
  const later = () => {
    if (!pending) {
      pending = true;
      requestAnimationFrame(() => {
        pending = false;
        mark(grid);
      });
    }
  };
  // the cells are filled, and more of them made, as the table is scrolled
  new MutationObserver(later).observe(grid, {childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'phone-title']});
  customElements.whenDefined('vaadin-grid').then(later);
}

function find(node) {
  if (node.nodeType !== Node.ELEMENT_NODE) {
    return;
  }
  if (node.localName === 'vaadin-grid') {
    watch(node);
  }
  node.querySelectorAll('vaadin-grid').forEach(watch);
}

find(document.documentElement);
new MutationObserver(changes => changes.forEach(change => change.addedNodes.forEach(find)))
    .observe(document.documentElement, {childList: true, subtree: true});
