import JSEncrypt from 'jsencrypt'

// 2048 位 RSA 公钥，对应后端 RSA_PRIVATE_KEY 环境变量注入的私钥。
// 私钥绝不放前端；如更换密钥对，需同时替换此公钥与后端 RSA_PRIVATE_KEY。
const publicKey = 'MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAqMzapIe7UM0d4Hf56ysZm4SVqOTI1n1fcNn5hUPbHPG0XX5s3Hqn06ebIxGKnuJR0ByK07J2KDDy7KzeCBQaqwbsz7tZ51zFiDuLCJ2IyRzPWdUOJnPUJGfRqh5MOrgPY+gyQamMQtYdT6eAnDP+MachgXMTrrRZbrnLc7IXPAnH9SFdkuMEf+lDlO3vsFL3Cu4UUwZ3Gfti/xU0BhjnJ6cclQdFLkIwxXkPGDLCtO8khyLE+UgU9PTG93ajuP2dhYKdx+UwKkeF8qvHsXiRoaLDsqN2dsWpLTtzv7WqQRhlFqs13Ok1nMYtJ5Pt3gB+i1hTNSMf8Xs9LmWTHCrarQIDAQAB'

// 加密：提交前对密码执行 2048 位 RSA 加密，避免明文传输
export function encrypt(txt) {
  const encryptor = new JSEncrypt()
  encryptor.setPublicKey(publicKey)
  return encryptor.encrypt(txt)
}
