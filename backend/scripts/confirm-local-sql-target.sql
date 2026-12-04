-- Verify server-reported identity on the connection that will perform the writes.
-- Do not use @@SERVERNAME: SQL can retain the hostname from before a Windows machine rename.
-- Return only a decision, never host, account, or connection details.
SELECT CASE WHEN
    CONVERT(varbinary(256), DB_NAME()) = CONVERT(varbinary(256), @database)
    AND CONVERT(int, SERVERPROPERTY('IsLocalDB')) = 0
    AND SERVERPROPERTY('InstanceName') IS NULL
    AND CONVERT(nvarchar(128), SERVERPROPERTY('MachineName')) COLLATE Latin1_General_100_CI_AS = @machine
    AND CONVERT(nvarchar(128), SERVERPROPERTY('ComputerNamePhysicalNetBIOS')) COLLATE Latin1_General_100_CI_AS = @machine
    AND CONVERT(nvarchar(40), CONNECTIONPROPERTY('auth_scheme')) IN (N'NTLM', N'KERBEROS')
    AND (CONVERT(nvarchar(40), CONNECTIONPROPERTY('net_transport')) = N'Shared memory'
         OR CONVERT(nvarchar(48), CONNECTIONPROPERTY('client_net_address')) IN (N'<local machine>', N'127.0.0.1', N'::1', N'::ffff:127.0.0.1'))
    THEN 1 ELSE 0 END;
