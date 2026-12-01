-- 칸·타입·NULL·기본값·PK·UNIQUE·FK를 한 줄씩. 마이그레이션 DB와 docs/erd-dbdiagram.sql DB를 비교할 때 씀
SELECT 'COL '||table_schema||'.'||table_name||'.'||column_name||' '||
       format_type(a.atttypid,a.atttypmod)||' null='||is_nullable||' def='||coalesce(regexp_replace(column_default,'::[a-z ]+(\[\])?','','g'),'-')
  FROM information_schema.columns c
  JOIN pg_attribute a ON a.attrelid=(quote_ident(table_schema)||'.'||quote_ident(table_name))::regclass AND a.attname=c.column_name
 WHERE table_schema IN ('auth','search','identity','master','source','dictionary','work','final','ops')
   AND (table_schema,table_name) IN (SELECT table_schema,table_name FROM information_schema.tables WHERE table_type='BASE TABLE')
UNION ALL
SELECT CASE con.contype WHEN 'p' THEN 'PK ' WHEN 'u' THEN 'UQ ' END||con.conrelid::regclass||' ('||
       (SELECT string_agg(attname,',' ORDER BY k.ord) FROM unnest(con.conkey) WITH ORDINALITY k(n,ord) JOIN pg_attribute ON attrelid=con.conrelid AND attnum=k.n)||')'
  FROM pg_constraint con JOIN pg_namespace n ON n.oid=con.connamespace
 WHERE con.contype IN ('p','u') AND n.nspname IN ('auth','search','identity','master','source','dictionary','work','final','ops')
UNION ALL
SELECT 'FK '||con.conrelid::regclass||' ('||
       (SELECT string_agg(attname,',' ORDER BY k.ord) FROM unnest(con.conkey) WITH ORDINALITY k(n,ord) JOIN pg_attribute ON attrelid=con.conrelid AND attnum=k.n)||') -> '||con.confrelid::regclass||' ('||
       (SELECT string_agg(attname,',' ORDER BY k.ord) FROM unnest(con.confkey) WITH ORDINALITY k(n,ord) JOIN pg_attribute ON attrelid=con.confrelid AND attnum=k.n)||')'
  FROM pg_constraint con JOIN pg_namespace n ON n.oid=con.connamespace
 WHERE con.contype='f' AND n.nspname IN ('auth','search','identity','master','source','dictionary','work','final','ops')
ORDER BY 1;
