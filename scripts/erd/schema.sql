-- 마이그레이션 DB의 테이블·칸·키·FK·설명을 JSON 한 줄로 (to_dbml.py 입력)
WITH s AS (SELECT unnest(ARRAY['auth','search','identity','master','source','dictionary','work','final','ops']) AS n)
SELECT json_build_object(
 'tables', (SELECT json_agg(json_build_object('schema',n.nspname,'name',c.relname,'note',obj_description(c.oid,'pg_class'),
     'cols',(SELECT json_agg(json_build_object('name',a.attname,'type',format_type(a.atttypid,a.atttypmod),'notnull',a.attnotnull,
                'def',pg_get_expr(d.adbin,d.adrelid),'note',col_description(c.oid,a.attnum)) ORDER BY a.attnum)
             FROM pg_attribute a LEFT JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum
             WHERE a.attrelid=c.oid AND a.attnum>0 AND NOT a.attisdropped),
     'keys',(SELECT json_agg(json_build_object('type',con.contype,'cols',
                (SELECT json_agg(attname ORDER BY k.ord) FROM unnest(con.conkey) WITH ORDINALITY k(x,ord) JOIN pg_attribute ON attrelid=con.conrelid AND attnum=k.x)) ORDER BY con.contype, con.conname)
             FROM pg_constraint con WHERE con.conrelid=c.oid AND con.contype IN ('p','u'))
   ) ORDER BY array_position(ARRAY['auth','search','identity','master','source','dictionary','work','final','ops'],n.nspname::text), c.relname)
   FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE c.relkind='r' AND n.nspname IN (SELECT n FROM s)),
 'fks', (SELECT json_agg(json_build_object('from',(SELECT nspname FROM pg_namespace WHERE oid=c1.relnamespace)||'.'||c1.relname,
     'fcols',(SELECT json_agg(attname ORDER BY k.ord) FROM unnest(con.conkey) WITH ORDINALITY k(x,ord) JOIN pg_attribute ON attrelid=con.conrelid AND attnum=k.x),
     'to',(SELECT nspname FROM pg_namespace WHERE oid=c2.relnamespace)||'.'||c2.relname,
     'tcols',(SELECT json_agg(attname ORDER BY k.ord) FROM unnest(con.confkey) WITH ORDINALITY k(x,ord) JOIN pg_attribute ON attrelid=con.confrelid AND attnum=k.x)) ORDER BY 1)
   FROM pg_constraint con JOIN pg_class c1 ON c1.oid=con.conrelid JOIN pg_class c2 ON c2.oid=con.confrelid
   WHERE con.contype='f' AND c1.relnamespace::regnamespace::text IN (SELECT n FROM s)));
