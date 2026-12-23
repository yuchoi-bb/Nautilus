/** 테스트용 가짜 Drive·Sheets. 앱이 쓰는 요청만 흉내 낸다. */
export function createFakeGoogle() {
  const files = [];
  const calls = [];
  const tabOf = (file, range) => {
    const m = /^'(.+)'!([A-Z])(\d*)(?::([A-Z])(\d*))?$/.exec(range);
    if (!m) throw new Error(`범위 모양이 이상함: ${range}`);
    const tab = file.tabs.find((t) => t.title === m[1]);
    if (!tab) throw new Error(`없는 탭: ${range}`);
    return { tab, col: m[2].charCodeAt(0) - 65, row: Number(m[3] || 1) - 1 };
  };
  const put = (rows, row, col, values) =>
    values.forEach((cells, r) =>
      cells.forEach((value, c) => {
        while (rows.length <= row + r) rows.push([]);
        rows[row + r][col + c] = value;
      })
    );
  const isBlank = (cells) => !cells?.some((v) => v);

  function handle(method, rawUrl, body) {
    calls.push(`${method} ${decodeURIComponent(rawUrl)}`);
    const url = new URL(rawUrl);
    const path = decodeURIComponent(url.pathname);
    const params = url.searchParams;

    if (path === '/drive/v3/files' && method === 'GET') {
      return { files: files.filter((f) => !f.trashed && f.properties?.nautilusData === '1').slice(0, 1).map(({ id }) => ({ id })) };
    }
    if (path === '/drive/v3/files') {
      const file = { id: `file${files.length + 1}`, trashed: false, ...body, tabs: [{ sheetId: 0, title: '시트1', rows: [] }] };
      files.push(file);
      return { id: file.id };
    }
    const file = files.find((f) => path.includes(`/${f.id}`));
    if (!file) return null;
    if (path.startsWith('/drive/v3/files/')) return { trashed: file.trashed };
    if (path.endsWith('/values:batchGet')) {
      return {
        valueRanges: params.getAll('ranges').map((range) => {
          const { tab, row } = tabOf(file, range);
          const rows = tab.rows.slice(row).map((cells) => Array.from(cells, (v) => v ?? ''));
          while (rows.length && isBlank(rows.at(-1))) rows.pop();
          return rows.length ? { values: rows } : {};
        }),
      };
    }
    if (path.endsWith('/values:batchUpdate')) {
      if (body.valueInputOption !== 'RAW') throw new Error('RAW가 아님');
      body.data.forEach(({ range, values }) => {
        const { tab, row, col } = tabOf(file, range);
        put(tab.rows, row, col, values);
      });
      return {};
    }
    if (path.endsWith(':append')) {
      const { tab } = tabOf(file, path.slice(path.indexOf('/values/') + 8, -':append'.length));
      let last = tab.rows.length;
      while (last && isBlank(tab.rows[last - 1])) last -= 1;
      tab.rows.splice(last, 0, body.values[0]);
      return {};
    }
    if (path.endsWith(':batchUpdate')) {
      body.requests.forEach(({ addSheet, updateCells, deleteSheet }) => {
        if (addSheet) file.tabs.push({ ...addSheet.properties, rows: [] });
        if (updateCells) {
          const tab = file.tabs.find((t) => t.sheetId === updateCells.start.sheetId);
          put(tab.rows, 0, 0, updateCells.rows.map((r) => r.values.map((v) => v.userEnteredValue.stringValue)));
        }
        if (deleteSheet) file.tabs = file.tabs.filter((t) => t.sheetId !== deleteSheet.sheetId);
      });
      return {};
    }
    return { sheets: file.tabs.map(({ sheetId, title }) => ({ properties: { sheetId, title } })) };
  }

  return {
    files,
    calls,
    handle,
    rows: (title, file = files[0]) => file.tabs.find((t) => t.title === title).rows,
    fetch: async (url, { method, body }) => {
      const result = handle(method, String(url), body && JSON.parse(body));
      return result
        ? new Response(JSON.stringify(result))
        : new Response(JSON.stringify({ error: { message: 'File not found' } }), { status: 404 });
    },
  };
}
